package dev.angel.sonora.engine.streaming.catalog

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.CandidateSelector
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.QualityOptionsFinder
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.chain.ProviderHealth
import dev.angel.sonora.engine.streaming.chain.SourcePolicySource
import dev.angel.sonora.engine.streaming.chain.TrackMatcher
import dev.angel.sonora.engine.streaming.chain.UrlPolicy
import dev.angel.sonora.engine.streaming.net.await
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * "Buscar mejor versión": la misma canción (título, artista y duración ±5 s) en tu biblioteca y en cada fuente
 * activa, con todos sus formatos, de mayor a menor calidad. El peso sale de la fuente, de una petición HEAD
 * (`Content-Length`) o, si no hay, se estima con bitrate × duración.
 */
class DefaultQualityOptionsFinder @Inject constructor(
    private val providers: Set<@JvmSuppressWildcards SourceProvider>,
    private val settings: CurrentSettings,
    private val library: LibraryRepository,
    private val health: ProviderHealth,
    private val network: NetworkStatus,
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val policy: SourcePolicySource,
) : QualityOptionsFinder {

    override suspend fun find(title: String, artist: String, durationMs: Long): List<QualityOption> =
        findProgressive(title, artist, durationMs).lastOrNull().orEmpty()

    /**
     * Lo de tu biblioteca primero y cada fuente en cuanto responde (YouTube suele tardar menos de un segundo; Internet
     * Archive, varios): cada entrega trae todo lo encontrado hasta ese momento, ya ordenado.
     */
    override fun findProgressive(title: String, artist: String, durationMs: Long): Flow<List<QualityOption>> = channelFlow {
        val reference = RemoteTrack(TrackSource.LOCAL, "", title, artist, durationMs = durationMs)
        val query = "$artist $title".trim()
        val lock = Mutex()
        val local = sized(localOptions(reference, query))
        val online = mutableListOf<QualityOption>()
        send(sortOptions(local))
        if (!network.canStream.value) return@channelFlow
        val current = settings.get()
        val sources = plansPerSource(current, includeOwnedFlac = false).values
        var pending = sources.size
        sources.forEach { plans ->
            launch {
                val found = sized(sourceOptions(plans, reference, query, current))
                lock.withLock {
                    online += found
                    pending--
                    // La copia de una cuenta sin verificar espera al final: si llega la versión oficial, no se muestra.
                    val shown = if (pending == 0) withoutImpostors(online) else online.filter { it.remote?.official != false }
                    if (found.isNotEmpty() || pending == 0) send(sortOptions(local + shown))
                }
            }
        }
    }

    private suspend fun sized(options: List<QualityOption>): List<QualityOption> =
        coroutineScope { options.map { option -> async { withSize(option) } }.awaitAll() }

    override suspend fun findFlac(title: String, artist: String, durationMs: Long): List<QualityOption> {
        if (!network.canStream.value) return emptyList()
        val current = settings.get()
        if (providers.none { it.id == ProviderId.OWNED_FLAC && it.isEnabled(current) }) {
            throw IOException("El catálogo FLAC propio no está configurado")
        }
        val reference = RemoteTrack(TrackSource.LOCAL, "", title, artist, durationMs = durationMs)
        val query = "$artist $title".trim()
        val options = onlineOptions(reference, query, includeOwnedFlac = true, failOnError = true)
            .filter { it.candidate.codec.isLossless }
            .map { withSize(it) }
        return sortOptions(options)
    }

    /**
     * Si la canción está en una versión oficial (YouTube Music o una cuenta verificada), no se ofrece la copia de una
     * cuenta sin verificar que usa el nombre del artista: en Audius, "Bad Bunny" (@BadBunnye, 431 seguidores) salía como
     * "la mejor calidad, 320 kbps". Sin versión oficial (un artista que solo está en Audius) se muestra todo.
     */
    private fun withoutImpostors(options: List<QualityOption>): List<QualityOption> {
        val hasOfficial = options.any { it.remote?.source == TrackSource.YOUTUBE || it.remote?.official == true }
        return if (hasOfficial) options.filter { it.remote?.official != false } else options
    }

    private fun sortOptions(options: List<QualityOption>): List<QualityOption> =
        // Dos videos de la misma canción en YouTube dan los mismos formatos: cada calidad se muestra una vez por fuente.
        options.distinctBy { option -> listOf(option.remote?.source ?: option.candidate.url) + formatKey(option.candidate) }
            // Un concierto es otra grabación: va al final y nunca como "la mejor".
            .sortedWith(compareBy<QualityOption> { it.remote?.live == true }.thenBy(CandidateSelector.BEST_FIRST) { it.candidate })

    private suspend fun localOptions(reference: RemoteTrack, query: String): List<QualityOption> = library.search(query).tracks
        .filter { !it.isRemote && TrackMatcher.sameSong(reference, it.title, it.artist, it.durationMs, TOLERANCE_MS) }
        .map { track ->
            QualityOption(
                remote = null,
                title = track.title,
                artist = track.artist,
                candidate = StreamCandidate(
                    ProviderId.FALLBACK,
                    track.uri,
                    track.mimeType,
                    track.bitrateKbps,
                    track.sampleRateHz,
                    track.bitDepth,
                    track.sizeBytes,
                ),
                sizeBytes = track.sizeBytes,
                sizeEstimated = false,
            )
        }

    /**
     * Una búsqueda por fuente y hasta [MATCHES_PER_SOURCE] coincidencias. Para YouTube se prueban los planes que buscan,
     * del mejor puntaje al peor, hasta que uno responda: InnerTube no busca (solo resuelve) y un plan puede fallar.
     */
    private suspend fun onlineOptions(
        reference: RemoteTrack,
        query: String,
        includeOwnedFlac: Boolean,
        failOnError: Boolean = false,
    ): List<QualityOption> = coroutineScope {
        val current = settings.get()
        plansPerSource(current, includeOwnedFlac).values.map { plans ->
            async {
                if (failOnError) {
                    flacOptions(plans.first { it.canSearch }, reference, query, current)
                } else {
                    sourceOptions(plans, reference, query, current)
                }
            }
        }.awaitAll().flatten()
    }

    /** Todos los planes de cada fuente, del mejor historial al peor: los que buscan y los que solo resuelven (InnerTube). */
    private suspend fun plansPerSource(current: StreamingSettings, includeOwnedFlac: Boolean): Map<TrackSource, List<SourceProvider>> {
        val active = providers.filter {
            it.id.source != null && it.isEnabled(current) && (it.id == ProviderId.OWNED_FLAC) == includeOwnedFlac
        }
        return active.groupBy { it.id.source!! }.mapValues { (_, list) ->
            health.order(list.map { it.id }).map { id -> list.first { it.id == id } }
        }
    }

    /**
     * Cada plan que busca, en orden, hasta que uno dé formatos: un plan puede fallar, no encontrar la canción o
     * encontrarla y no poder sacar el audio. Lo encontrado se resuelve con cualquier plan de la fuente (un id de YouTube
     * sirve a NewPipe, yt-dlp e InnerTube), como hace el reproductor; si no, la canción sonaba y no salían formatos.
     */
    private suspend fun sourceOptions(
        plans: List<SourceProvider>,
        reference: RemoteTrack,
        query: String,
        current: StreamingSettings,
    ): List<QualityOption> = coroutineScope {
        for (searcher in plans.filter { it.canSearch }) {
            val found = attempt(searchLimit(searcher)) { searcher.search(query, SEARCH_LIMIT) }.orEmpty()
            val matches = matchesIn(found, reference)
            if (matches.isEmpty()) continue
            val resolvers = listOf(searcher) + plans.filter { it != searcher }
            val options = matches.map { match ->
                async { firstResolve(resolvers, match, current) }
            }.awaitAll().flatten()
            if (options.isNotEmpty()) return@coroutineScope options
        }
        emptyList()
    }

    private suspend fun firstResolve(resolvers: List<SourceProvider>, match: RemoteTrack, current: StreamingSettings): List<QualityOption> {
        for (resolver in resolvers) {
            val resolved = attempt { resolver.resolve(match) }.orEmpty()
            val options = optionsFor(match, resolved, current)
            if (options.isNotEmpty()) return options
        }
        return emptyList()
    }

    private suspend fun flacOptions(
        provider: SourceProvider,
        reference: RemoteTrack,
        query: String,
        current: StreamingSettings,
    ): List<QualityOption> {
        val limit = searchLimit(provider)
        val found = withTimeoutOrNull(limit) { provider.search(query, SEARCH_LIMIT) } ?: throw IOException("FLAC search timed out")
        return matchesIn(found, reference).flatMap { match ->
            val resolved = withTimeoutOrNull(limit) { provider.resolve(match) } ?: throw IOException("FLAC resolution timed out")
            optionsFor(match, resolved, current)
        }
    }

    /** Hasta [MATCHES_PER_SOURCE] de estudio y otros tantos conciertos descargables de la misma canción. */
    private fun matchesIn(found: List<RemoteTrack>, reference: RemoteTrack): List<RemoteTrack> {
        val matches = found.filter { !it.live }
            .filter { TrackMatcher.sameSong(reference, it.title, it.artist, it.durationMs, TOLERANCE_MS) }
            .take(MATCHES_PER_SOURCE)
        val concerts = found.filter { it.downloadable && TrackMatcher.sameSongLive(reference, it) }.take(MATCHES_PER_SOURCE)
        return matches + concerts
    }

    private fun optionsFor(match: RemoteTrack, resolved: List<StreamCandidate>, current: StreamingSettings): List<QualityOption> {
        val formats = resolved.filter { UrlPolicy.allows(it.provider, it.url, current, policy.current) }
            // De un concierto solo interesa lo que no hay de estudio: el sin pérdida.
            .filter { !match.live || it.codec.isLossless }
        val title = if (match.live) "${match.title} · ${match.album}" else match.title
        // Todas las calidades que ofrece (de YouTube: Opus ~160/70/50 y AAC 128/48 kbps), cada una una sola vez.
        return formats.sortedWith(CandidateSelector.BEST_FIRST).distinctBy(::formatKey)
            .map { QualityOption(match, title, match.artist, it, it.sizeBytes, sizeEstimated = false) }
    }

    private fun searchLimit(provider: SourceProvider): Duration =
        provider.searchTimeout ?: if (provider.id == ProviderId.ARCHIVE) config.archiveTimeout else config.requestTimeout

    /** Mismo códec y bitrate nominal (un Opus de 152 y uno de 160 kbps son la misma calidad). */
    private fun formatKey(candidate: StreamCandidate): List<Any?> = listOf(
        candidate.codec,
        candidate.bitrateKbps?.let(QualityClassifier::nominalKbps),
        candidate.bitDepth,
        candidate.sampleRateHz.takeIf { candidate.codec.isLossless },
    )

    private suspend fun withSize(option: QualityOption): QualityOption {
        if (option.sizeBytes != null) return option
        val exact = if (option.isLocal) null else headLength(option.candidate) ?: rangeLength(option.candidate)
        if (exact != null) return option.copy(sizeBytes = exact)
        val kbps = option.candidate.bitrateKbps ?: return option
        val durationMs = option.remote?.durationMs ?: return option
        // peso (bytes) = kbps × 1000 / 8 × segundos
        return option.copy(sizeBytes = kbps * BYTES_PER_KBIT * durationMs / MS_PER_SECOND, sizeEstimated = true)
    }

    private suspend fun headLength(candidate: StreamCandidate): Long? = attempt {
        val request = Request.Builder().url(candidate.url).head().apply { candidate.headers.forEach { (k, v) -> header(k, v) } }.build()
        client.newCall(request).await().use { response -> response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 } }
    }

    /**
     * Algunos servidores (los nodos de Audius) no responden HEAD: se pide solo el primer byte y el total viene en
     * `Content-Range: bytes 0-0/<total>`.
     */
    private suspend fun rangeLength(candidate: StreamCandidate): Long? = attempt {
        val request = Request.Builder().url(candidate.url).header("Range", "bytes=0-0").apply {
            candidate.headers.forEach { (k, v) -> header(k, v) }
        }.build()
        client.newCall(request).await().use { response ->
            response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()?.takeIf { it > 0 }
        }
    }

    private suspend fun <T> attempt(limit: Duration = config.requestTimeout, block: suspend () -> T): T? = try {
        withTimeoutOrNull(limit) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Una fuente que falla no impide mostrar las demás.
        @Suppress("TooGenericExceptionCaught") _: Exception,
    ) {
        null
    }

    private companion object {
        // Otra subida de la misma grabación puede traer un par de segundos de silencio de más.
        val TOLERANCE_MS = 5.seconds.inWholeMilliseconds
        const val SEARCH_LIMIT = 8
        const val MATCHES_PER_SOURCE = 2
        const val BYTES_PER_KBIT = 125L
        const val MS_PER_SECOND = 1000L
    }
}
