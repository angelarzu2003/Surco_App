package dev.angel.sonora.engine.streaming.catalog

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.CandidateSelector
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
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
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * "Buscar mejor versión": la misma canción (título, artista y duración ±3 s) en tu biblioteca y en cada fuente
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

    override suspend fun find(title: String, artist: String, durationMs: Long): List<QualityOption> = coroutineScope {
        val reference = RemoteTrack(TrackSource.LOCAL, "", title, artist, durationMs = durationMs)
        val query = "$artist $title".trim()
        val local = async { localOptions(reference, query) }
        val online = if (network.canStream.value) onlineOptions(reference, query, includeOwnedFlac = false) else emptyList()
        val sized = (local.await() + online).map { option -> async { withSize(option) } }.awaitAll()
        sortOptions(sized)
    }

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
        val enabled = providers.filter {
            it.id.source != null && it.canSearch && it.isEnabled(current) && (it.id == ProviderId.OWNED_FLAC) == includeOwnedFlac
        }
        val perSource = enabled.groupBy { it.id.source!! }.mapValues { (_, list) ->
            val order = health.order(list.map { it.id })
            order.map { id -> list.first { it.id == id } }
        }
        perSource.values.map { candidates ->
            async {
                val (provider, found) = if (failOnError) {
                    val provider = candidates.first()
                    val limit = searchLimit(provider)
                    provider to (
                        withTimeoutOrNull(limit) { provider.search(query, SEARCH_LIMIT) }
                            ?: throw IOException("FLAC search timed out")
                        )
                } else {
                    firstSearch(candidates, query) ?: return@async emptyList()
                }
                val limit = searchLimit(provider)
                val matches = found.filter { !it.live }
                    .filter { TrackMatcher.sameSong(reference, it.title, it.artist, it.durationMs, TOLERANCE_MS) }
                    .take(MATCHES_PER_SOURCE)
                val concerts = found.filter { it.downloadable && TrackMatcher.sameSongLive(reference, it) }.take(MATCHES_PER_SOURCE)
                (matches + concerts).flatMap { match ->
                    val resolved = if (failOnError) {
                        withTimeoutOrNull(limit) { provider.resolve(match) }
                            ?: throw IOException("FLAC resolution timed out")
                    } else {
                        attempt { provider.resolve(match) }.orEmpty()
                    }
                    val formats = resolved.filter { UrlPolicy.allows(it.provider, it.url, current, policy.current) }
                        // De un concierto solo interesa lo que no hay de estudio: el sin pérdida.
                        .filter { !match.live || it.codec.isLossless }
                    val title = if (match.live) "${match.title} · ${match.album}" else match.title
                    // Todas las calidades que ofrece (de YouTube: Opus ~160/70/50 y AAC 128/48 kbps), cada una una sola vez.
                    formats.sortedWith(CandidateSelector.BEST_FIRST).distinctBy(::formatKey)
                        .map { QualityOption(match, title, match.artist, it, it.sizeBytes, sizeEstimated = false) }
                }
            }
        }.awaitAll().flatten()
    }

    private fun searchLimit(provider: SourceProvider): Duration =
        provider.searchTimeout ?: if (provider.id == ProviderId.ARCHIVE) config.archiveTimeout else config.requestTimeout

    /** El primer plan cuya búsqueda devuelve algo, con lo que encontró; quien encontró es quien resuelve. */
    private suspend fun firstSearch(candidates: List<SourceProvider>, query: String): Pair<SourceProvider, List<RemoteTrack>>? {
        for (provider in candidates) {
            val found = attempt(searchLimit(provider)) { provider.search(query, SEARCH_LIMIT) }.orEmpty()
            if (found.isNotEmpty()) return provider to found
        }
        return null
    }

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
        val TOLERANCE_MS = 3.seconds.inWholeMilliseconds
        const val SEARCH_LIMIT = 8
        const val MATCHES_PER_SOURCE = 2
        const val BYTES_PER_KBIT = 125L
        const val MS_PER_SECOND = 1000L
    }
}
