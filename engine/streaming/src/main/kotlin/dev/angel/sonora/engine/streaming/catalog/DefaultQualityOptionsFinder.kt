package dev.angel.sonora.engine.streaming.catalog

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.AudioCodec
import dev.angel.sonora.core.domain.model.CandidateSelector
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.streaming.BetterVersions
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.QualityOptionsFinder
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.artwork.SongNameParser
import dev.angel.sonora.engine.streaming.chain.ProviderHealth
import dev.angel.sonora.engine.streaming.chain.SourcePolicySource
import dev.angel.sonora.engine.streaming.chain.TrackMatcher
import dev.angel.sonora.engine.streaming.chain.UrlPolicy
import dev.angel.sonora.engine.streaming.net.playerRequest
import dev.angel.sonora.engine.streaming.net.read
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import javax.inject.Inject
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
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
    override fun findProgressive(title: String, artist: String, durationMs: Long, uri: String): Flow<List<QualityOption>> = channelFlow {
        val reference = RemoteTrack(TrackSource.LOCAL, "", title, artist, durationMs = durationMs)
        val own = RemoteTrack.parseUri(uri)?.let { (source, id) -> reference.copy(source = source, sourceId = id) }
        val query = "$artist $title".trim()
        val lock = Mutex()
        val local = sized(localOptions(reference, query))
        val online = mutableListOf<QualityOption>()
        send(sortOptions(local))
        if (!network.canStream.value) return@channelFlow
        val current = settings.get()
        val sources = plansPerSource(current)
        var pending = sources.size
        sources.forEach { (source, plans) ->
            launch {
                sourceOptions(plans, reference, own?.takeIf { it.source == source }, current).collect { options ->
                    val found = sized(options)
                    lock.withLock {
                        online += found
                        // La copia de una cuenta sin verificar espera al final: si llega la versión oficial, no se muestra.
                        send(sortOptions(local + online.filter { it.remote?.official != false }))
                    }
                }
                lock.withLock { if (--pending == 0) send(sortOptions(local + withoutImpostors(online))) }
            }
        }
    }

    private suspend fun sized(options: List<QualityOption>): List<QualityOption> =
        coroutineScope { options.map { option -> async { withSize(option) } }.awaitAll() }

    override suspend fun findFlac(title: String, artist: String, durationMs: Long): List<QualityOption> =
        findFlacProgressive(title, artist, durationMs).lastOrNull().orEmpty()

    /** Que falle un archivo no descarta los demás; si no quedó ninguno, se dice que falló y no que no existe. */
    override fun findFlacProgressive(title: String, artist: String, durationMs: Long): Flow<List<QualityOption>> = flow {
        if (!network.canStream.value) return@flow
        val current = settings.get()
        val provider = providers.firstOrNull { it.id == ProviderId.OWNED_FLAC && it.isEnabled(current) }
            ?: throw IOException("El catálogo FLAC propio no está configurado")
        val reference = RemoteTrack(TrackSource.LOCAL, "", title, artist, durationMs = durationMs)
        val limit = searchLimit(provider)
        val matches = withTimeoutOrNull(limit) { flacMatches(provider, reference) } ?: throw IOException("FLAC search timed out")
        val found = mutableListOf<QualityOption>()
        var failed = false
        // Uno por uno: el sitio lleva la cuenta en una sola sesión y dos a la vez se estorban.
        for (match in matches) {
            val formats = attempt(limit) { provider.resolve(match) }
            if (formats == null) failed = true
            val options = optionsFor(match, formats.orEmpty(), current).filter { it.candidate.codec.isLossless }.map { withSize(it) }
            found += options
            if (options.isNotEmpty()) emit(sortOptions(found))
        }
        if (found.isEmpty() && failed) throw IOException("FLAC resolution failed")
    }

    /**
     * Más exigente que [find], porque aquí nadie mira la versión antes de bajarla: mismo título, artista y duración, sin
     * conciertos ni copias de cuentas sin verificar. El catálogo FLAC va canción por canción, con su botón.
     */
    override suspend fun findBetter(track: Track, than: QualityLevel): BetterVersions {
        if (!network.canStream.value) return BetterVersions(complete = false)
        val (source, id) = RemoteTrack.parseUri(track.uri) ?: (TrackSource.LOCAL to "")
        val song = RemoteTrack(source, id, track.title, track.artist, durationMs = track.durationMs)
        // Sin artista no se puede saber si es la misma; a veces lo dice el título ("Shakira - Hips Don't Lie").
        val inTitle = TrackMatcher.namedInTitle(song.copy(artist = song.artist.ifBlank { NO_ARTIST }))
        val names = listOfNotNull(song.takeIf { it.artist.isNotBlank() }, inTitle)
        if (names.isEmpty()) return BetterVersions()
        val current = settings.get()
        // De una que ya está en Alta solo interesa la sin pérdida, y YouTube y Audius no la tienen.
        val asked = if (than > QualityLevel.HIGH) SOURCES_FOR_BETTER else LOSSLESS_SOURCES
        val plans = plansPerSource(current).filterKeys { it in asked }.values
        val answers = coroutineScope { plans.map { async { sameRecordingIn(it, names, current) } }.awaitAll() }
        val better = sortOptions(answers.flatMap { it.options }.filter { it.candidate.quality < than })
            .distinctBy { it.candidate.quality }
        // Con una en Alta ya no vale la pena volver por lo que tuviera la fuente que falló.
        val enough = better.any { it.candidate.quality <= QualityLevel.HIGH }
        return BetterVersions(better.map { withSize(it) }, complete = enough || answers.all { it.complete })
    }

    /** Los formatos de la misma grabación en una fuente; a medias si alguno de sus [plans] falló y puede haber más. */
    private suspend fun sameRecordingIn(
        plans: List<SourceProvider>,
        names: List<RemoteTrack>,
        current: StreamingSettings,
    ): BetterVersions {
        // Una descargada de esta fuente ya se sabe cuál es: no se busca.
        val known = names.first().takeIf { it.source == plans.first().id.source }
        val (match, sure) = if (known == null) findRecording(plans.filter { it.canSearch }, names) else known to true
        return if (match == null) BetterVersions(complete = sure) else formatsUntilOpus(match, plans, current)
    }

    /** La grabación según el primer buscador que conteste, y si es seguro: lo que no halla el de respaldo quizá sí esté. */
    private suspend fun findRecording(searchers: List<SourceProvider>, names: List<RemoteTrack>): Pair<RemoteTrack?, Boolean> {
        searchers.forEachIndexed { index, searcher ->
            val found = attempt(searchLimit(searcher)) { recordingIn(searcher, names) }
            if (found != null) return found.firstOrNull() to (index == 0)
        }
        return null to searchers.isEmpty()
    }

    /**
     * La grabación (una o ninguna) en el catálogo de [searcher]: con dos búsquedas por su nombre como mucho y, a la vez para no
     * alargar cada canción, en los discos de su artista.
     */
    private suspend fun recordingIn(searcher: SourceProvider, names: List<RemoteTrack>): List<RemoteTrack> = coroutineScope {
        fun closest(name: RemoteTrack, found: List<RemoteTrack>) = found
            .filter { it.official != false && sameRecording(name, it) }
            .minByOrNull { lengthGap(name, it) }
        val byArtist = async { names.firstNotNullOfOrNull { name -> closest(name, searcher.songsBy(name.artist)) } }
        val byName = names.flatMap { name -> queriesFor(name).take(MAX_BETTER_QUERIES / names.size).map { name to it } }
            .firstNotNullOfOrNull { (name, query) -> closest(name, searcher.search(query, SEARCH_LIMIT)) }
        if (byName != null) byArtist.cancel()
        listOfNotNull(byName ?: byArtist.await())
    }

    /** Los videos suelen llamarse "Artista - Título" y estar en el canal "ArtistaVEVO": se compara sin esos adornos. */
    private fun sameRecording(name: RemoteTrack, found: RemoteTrack): Boolean {
        val title = if (TrackMatcher.sameTitle(name, found)) name.title else found.title
        val plain = found.copy(title = title, artist = TrackMatcher.channelArtist(found.artist))
        return TrackMatcher.sameRecording(name, plain, SAME_RECORDING_MS)
    }

    /**
     * Un plan tras otro hasta tener el Opus, lo mejor que hay en YouTube. "YouTube directo" solo tiene AAC: preguntarle
     * siempre gastaba en cada canción una de las peticiones que YouTube admite por hora. yt-dlp, que es lento, al final.
     */
    private suspend fun formatsUntilOpus(match: RemoteTrack, plans: List<SourceProvider>, current: StreamingSettings): BetterVersions {
        val formats = mutableListOf<StreamCandidate>()
        var failed = false
        for (plan in plans.sortedBy { LAST_FOR_OPUS.indexOf(it.id) }) {
            if (!canAdd(plan, formats)) continue
            val found = attempt(searchLimit(plan)) { plan.resolve(match) }
            // La canción está: si no dio ningún audio, también es que falló.
            if (found.isNullOrEmpty()) failed = true else formats += found
        }
        return BetterVersions(optionsFor(match, formats, current), complete = !failed || formats.any { it.codec == AudioCodec.OPUS })
    }

    /** Si [plan] puede dar algo mejor que lo que ya hay: el Opus o, "YouTube directo", algún audio cuando no hay ninguno. */
    private fun canAdd(plan: SourceProvider, formats: List<StreamCandidate>): Boolean =
        if (plan.id == ProviderId.INNERTUBE) formats.isEmpty() else formats.none { it.codec == AudioCodec.OPUS }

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

    /** Todos los planes de cada fuente, del mejor historial al peor: los que buscan y los que solo resuelven (InnerTube). */
    private suspend fun plansPerSource(current: StreamingSettings): Map<TrackSource, List<SourceProvider>> {
        // El catálogo FLAC va aparte, con su botón ([findFlac]).
        val active = providers.filter { it.id.source != null && it.id != ProviderId.OWNED_FLAC && it.isEnabled(current) }
        return active.groupBy { it.id.source!! }.mapValues { (_, list) ->
            health.order(list.map { it.id }).map { id -> list.first { it.id == id } }
        }
    }

    /**
     * Cada plan que busca, en orden, hasta que uno dé formatos: un plan puede fallar, no encontrar la canción o
     * encontrarla y no poder sacar el audio. Entrega los formatos en cuanto los tiene.
     *
     * Se juntan los de todos los planes de la fuente (un id de YouTube sirve a cualquiera). Antes valían solo los del
     * primero que contestara, y no todos dan lo mismo: YouTube directo solo tiene AAC y NewPipe también Opus. yt-dlp, que
     * sin servidor propio tarda varios segundos, solo si a los demás les faltó algo.
     *
     * [own] es la canción que se tocó, si es de esta fuente: ya se sabe cuál es y sus formatos salen sin buscarla. Antes se
     * buscaba por su nombre y a veces no se hallaba ni a sí misma: la de un concierto en 24 bits de Internet Archive decía
     * "No se encontró otra versión" (26/12/2026). La búsqueda sigue solo si puede sumar algo mejor.
     */
    private fun sourceOptions(
        plans: List<SourceProvider>,
        reference: RemoteTrack,
        own: RemoteTrack?,
        current: StreamingSettings,
    ): Flow<List<QualityOption>> = flow {
        val mine = own?.let { formatsFrom(plans.filter { it.id != ProviderId.YTDLP }, listOf(it), current) }.orEmpty()
        if (mine.isNotEmpty()) emit(mine)
        if (mine.any { it.candidate.codec == AudioCodec.OPUS || it.candidate.quality == QualityLevel.HI_RES }) return@flow
        for (searcher in plans.filter { it.canSearch }) {
            // El que la encontró va primero: a igual formato, se queda el suyo.
            val (backups, others) = (plans - searcher).partition { it.id == ProviderId.YTDLP }
            val matches = attempt(searchLimit(searcher)) { findMatches(searcher, reference) }.orEmpty()
            val found = formatsFrom(listOf(searcher) + others, matches, current)
            if (found.isNotEmpty()) emit(found)
            val complete = found.any { it.candidate.codec == AudioCodec.OPUS }
            val extra = if (complete) emptyList() else formatsFrom(backups, matches, current)
            if (extra.isNotEmpty()) emit(extra)
            if (found.isNotEmpty() || extra.isNotEmpty()) break
        }
    }

    /** Los formatos de cada coincidencia, sumando lo que da cada uno de [plans]; el que falla no quita los de los demás. */
    private suspend fun formatsFrom(
        plans: List<SourceProvider>,
        matches: List<RemoteTrack>,
        current: StreamingSettings,
    ): List<QualityOption> = coroutineScope {
        matches.map { match ->
            async {
                val resolved = plans.map { plan -> async { attempt(searchLimit(plan)) { plan.resolve(match) }.orEmpty() } }
                    .awaitAll().flatten()
                optionsFor(match, resolved, current)
            }
        }.awaitAll().flatten()
    }

    /** La canción en el catálogo de [searcher]: por su nombre y, donde eso no basta, en los discos de su artista. */
    private suspend fun findMatches(searcher: SourceProvider, reference: RemoteTrack): List<RemoteTrack> = coroutineScope {
        val byArtist = async { attempt { artistMatches(searcher, reference) }.orEmpty() }
        val named = namedMatches(searcher, reference)
        if (named.any { !it.live }) {
            byArtist.cancel()
            named
        } else {
            byArtist.await() + named
        }
    }

    /** Si no está entre los discos de su artista y la subió otro canal, entre los del que dice el título, que tiene que ser igual. */
    private suspend fun artistMatches(searcher: SourceProvider, reference: RemoteTrack): List<RemoteTrack> =
        matchesIn(searcher.songsBy(reference.artist), reference).ifEmpty {
            val named = TrackMatcher.namedInTitle(reference) ?: return@ifEmpty emptyList()
            matchesIn(searcher.songsBy(named.artist), named).filter { TrackMatcher.sameTitle(named, it) }
        }

    /**
     * Primero con el nombre tal cual y, si no sale, sin adornos ("(Official Video)", "feat. …"): Audius, Jamendo o Internet
     * Archive buscan todas las palabras y con ellos no encontraban nada.
     */
    private suspend fun namedMatches(searcher: SourceProvider, reference: RemoteTrack): List<RemoteTrack> {
        // La página de FLAC ya entrega todas sus filas de una vez: el Hi-Res puede estar en las últimas.
        val limit = if (searcher.id == ProviderId.OWNED_FLAC) FLAC_SEARCH_LIMIT else SEARCH_LIMIT
        for (query in queriesFor(reference)) {
            val matches = matchesIn(searcher.search(query, limit), reference)
            if (matches.isNotEmpty()) return matches
        }
        return emptyList()
    }

    private fun queriesFor(reference: RemoteTrack): List<String> =
        (listOf("${reference.artist} ${reference.title}".trim()) + SongNameParser.parse(reference.title, reference.artist).queries)
            .distinctBy { it.lowercase() }
            .take(MAX_QUERIES)

    /**
     * Un video subido por otro canal ("Shakira - Hips Don't Lie", de "7clouds Rock") no salía nunca: el canal no es el
     * artista. Si con él no hay nada, se busca con el artista que dice el título, y entonces el nombre tiene que ser igual.
     */
    private suspend fun flacMatches(provider: SourceProvider, reference: RemoteTrack): List<RemoteTrack> =
        findMatches(provider, reference).ifEmpty {
            val named = TrackMatcher.namedInTitle(reference) ?: return@ifEmpty emptyList()
            findMatches(provider, named).filter { TrackMatcher.sameTitle(named, it) }
        }

    /**
     * Hasta [MATCHES_PER_SOURCE] de estudio y otros tantos conciertos descargables de la misma canción. Primero las del
     * título exacto y luego la duración más parecida: "Canción (Remix)" también coincide y le quitaba el lugar a la buena.
     */
    private fun matchesIn(found: List<RemoteTrack>, reference: RemoteTrack): List<RemoteTrack> {
        val matches = found.filter { !it.live }
            .map { fixSwappedName(it, reference) }
            .filter { TrackMatcher.sameSong(reference, it.title, it.artist, it.durationMs, TOLERANCE_MS) }
            .sortedWith(compareBy({ !TrackMatcher.sameTitle(reference, it) }, { lengthGap(reference, it) }))
        val concerts = found.filter { it.downloadable && TrackMatcher.sameSongLive(reference, it) }
        return firstOnes(matches, reference) + firstOnes(concerts, reference)
    }

    /**
     * Las primeras [MATCHES_PER_SOURCE] y, si más abajo hay una que por lo que pesa tiene que ser Hi-Res, esa en vez de la
     * última: como solo se abren las primeras, el Hi-Res nunca salía si no era una de ellas.
     */
    private fun firstOnes(matches: List<RemoteTrack>, reference: RemoteTrack): List<RemoteTrack> {
        val first = matches.take(MATCHES_PER_SOURCE)
        if (first.any { weighsLikeHiRes(it, reference) }) return first
        val hiRes = matches.firstOrNull { weighsLikeHiRes(it, reference) && TrackMatcher.sameTitle(reference, it) } ?: return first
        return first.dropLast(1) + hiRes
    }

    /** Más de lo que ocupa un CD sin comprimir solo puede ser Hi-Res; más de lo que ocupa el mayor Hi-Res, un disco entero. */
    private fun weighsLikeHiRes(track: RemoteTrack, reference: RemoteTrack): Boolean {
        val lastsMs = track.durationMs.takeIf { it > 0 } ?: reference.durationMs
        val kbps = QualityClassifier.estimateBitrateKbps(track.sizeBytes, lastsMs) ?: return false
        return kbps in CD_KBPS..MAX_HI_RES_KBPS
    }

    /** En los FLAC el nombre sale del archivo, y algunos vienen "Título - Artista": si al revés es la canción, se voltea. */
    private fun fixSwappedName(track: RemoteTrack, reference: RemoteTrack): RemoteTrack {
        val swapped = track.copy(title = track.artist, artist = track.title)
        val isSwapped = track.source == TrackSource.OWNED_FLAC && reference.artist.isNotBlank() &&
            TrackMatcher.sameTitle(reference, swapped) &&
            TrackMatcher.sameSong(reference, swapped.title, swapped.artist, swapped.durationMs, TOLERANCE_MS)
        return if (isSwapped) swapped else track
    }

    /** Segundos de diferencia; si alguna no dice cuánto dura, detrás de las que sí. */
    private fun lengthGap(reference: RemoteTrack, other: RemoteTrack): Long {
        val known = reference.durationMs > 0 && other.durationMs > 0
        return if (known) abs(reference.durationMs - other.durationMs) / MS_PER_SECOND else Long.MAX_VALUE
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
        client.newCall(request).read { response -> response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 } }
    }

    /**
     * Algunos servidores (los nodos de Audius) no responden HEAD: se pide solo el primer byte y el total viene en
     * `Content-Range: bytes 0-0/<total>`.
     */
    private suspend fun rangeLength(candidate: StreamCandidate): Long? = attempt {
        client.newCall(candidate.playerRequest("bytes=0-0")).read { response ->
            response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()?.takeIf { it > 0 }
        }
    }

    private suspend fun <T> attempt(limit: Duration = config.requestTimeout, block: suspend () -> T): T? = try {
        withTimeoutOrNull(limit) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Una fuente que falla no impide mostrar las demás.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.SEARCH_QUALITY_OPTIONS, e)
        null
    }

    private companion object {
        // Otra subida de la misma grabación puede traer un par de segundos de silencio de más.
        val TOLERANCE_MS = 5.seconds.inWholeMilliseconds

        /** Lo que se baja solo tiene que durar casi lo mismo (lo que tolera el Plan D al cambiar de fuente). */
        val SAME_RECORDING_MS = 3.seconds.inWholeMilliseconds

        /** Ningún artista se llama así: el del título siempre es otro. */
        const val NO_ARTIST = "artista desconocido"
        val SOURCES_FOR_BETTER = setOf(TrackSource.YOUTUBE, TrackSource.AUDIUS, TrackSource.JAMENDO, TrackSource.ARCHIVE)
        val LOSSLESS_SOURCES = setOf(TrackSource.JAMENDO, TrackSource.ARCHIVE)

        /** Los demás (-1) van antes, en su orden de siempre. */
        val LAST_FOR_OPUS = listOf(ProviderId.INNERTUBE, ProviderId.YTDLP)
        const val SEARCH_LIMIT = 8
        const val FLAC_SEARCH_LIMIT = 16

        /** 16 bits × 44 100 Hz × 2 canales, y 24 bits × 192 000 Hz × 2 canales. */
        const val CD_KBPS = 1_411
        const val MAX_HI_RES_KBPS = 9_216
        const val MAX_BETTER_QUERIES = 2
        const val MAX_QUERIES = 3
        const val MATCHES_PER_SOURCE = 2
        const val BYTES_PER_KBIT = 125L
        const val MS_PER_SECOND = 1000L
    }
}
