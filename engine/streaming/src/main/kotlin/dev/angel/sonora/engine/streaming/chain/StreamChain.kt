package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.model.CandidateSelector
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityProfile
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.ResolvedStream
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.core.domain.streaming.StartupLog
import dev.angel.sonora.core.domain.streaming.StartupResolution
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.engine.streaming.di.StreamingScope
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/** Ningún plan pudo entregar audio para la canción. */
open class NoStreamException(message: String) : IOException(message)

/** El proveedor devolvió URLs fuera de sus dominios permitidos (ver [UrlPolicy]). */
class DisallowedUrlException : IOException("URL no permitida")

/** Sin red (o en "Solo descargadas"): ni se intenta, y no cuenta como fallo de ningún proveedor. */
class OfflineException : NoStreamException("Sin conexión")

/**
 * Cadena de respaldo (ADR 0007): Plan 0 (descarga) → caché de URLs → proveedores de la fuente ordenados
 * por puntaje (para YouTube: A NewPipe, B yt-dlp, C Piped) → Plan D (la misma canción en otra fuente).
 */
@Singleton
class StreamChain @Inject constructor(
    providers: Set<@JvmSuppressWildcards SourceProvider>,
    private val settings: CurrentSettings,
    private val remoteTracks: RemoteTrackRepository,
    private val downloads: DownloadStore,
    private val library: LibraryRepository,
    private val health: ProviderHealth,
    private val config: ResilienceConfig,
    private val clock: Clock,
    private val network: NetworkStatus,
    private val policy: SourcePolicySource,
    @StreamingScope private val scope: CoroutineScope,
    private val probe: StreamProbe,
    private val startup: StartupLog,
    private val lossless: LosslessSource,
) : StreamResolver {

    private val providers: Map<ProviderId, SourceProvider> = providers.associateBy { it.id }
    private val urlCache = LruCache<String, StreamCandidate>(URL_CACHE_SIZE)

    /** Lo que se entregó por canción (incluidas descargas), para el indicador de calidad. */
    private val served = LruCache<String, ResolvedStream>(URL_CACHE_SIZE)

    /**
     * Planes cuyo audio no se pudo reproducir para cada canción (p. ej. YouTube contestó 403 a la URL que dieron), con
     * la hora del fallo. Resolver sí les sale bien, así que su puntaje casi no baja: sin esto el reintento le volvía a
     * pedir la canción al mismo plan, recibía otra URL igual de rechazada y terminaba saltando a la siguiente.
     */
    private val failedPlayback = LruCache<String, Map<ProviderId, Long>>(URL_CACHE_SIZE)

    /** Canciones que el reproductor ya abrió: cambiarles el archivo (Opus → FLAC) rompería el siguiente salto o reintento. */
    private val opened = LruCache<String, Boolean>(URL_CACHE_SIZE)

    /** Canciones ya buscadas en FLAC en este proceso: casi ninguna está y no se repite la búsqueda. */
    private val searchedLossless = LruCache<String, Boolean>(URL_CACHE_SIZE)

    /** Bloqueos repartidos por clave: memoria fija aunque se escuchen miles de canciones. */
    private val locks = Array(LOCK_STRIPES) { Mutex() }

    /** Planes que ya respondieron en este proceso; los demás tienen el margen de arranque en frío. */
    private val warm: MutableSet<ProviderId> = ConcurrentHashMap.newKeySet()

    /**
     * Planes cuyo último intento se pasó de tiempo (red lenta): el siguiente tiene el margen largo en vez de 3 s, si no,
     * con la red lenta ninguna canción alcanzaba a resolverse.
     */
    private val slow: MutableSet<ProviderId> = ConcurrentHashMap.newKeySet()

    /** Planes que ya se intentaron preparar en este proceso: se hace una sola vez, salga bien o mal. */
    private val prepared: MutableSet<ProviderId> = ConcurrentHashMap.newKeySet()

    /**
     * Las canciones con descarga terminada (solo esas tienen archivo: una en cola o fallida suena igual por la red), al
     * día con la base. En el teléfono, mirar todos los estados mandaba al camino lento canciones con una descarga en cola
     * y les sumaba ~300 ms. null hasta su primer dato: mientras
     * tanto no hay camino rápido en [resolve] y todo va por el de siempre, que mira la base. Se empieza a vigilar con la
     * primera canción que se pide, no al crear la cadena: así abrir la app no abre la base antes de tiempo.
     */
    @Volatile private var withDownload: Set<String>? = null
    private val watchingDownloads = AtomicBoolean(false)

    private fun watchDownloads() {
        if (!watchingDownloads.compareAndSet(false, true)) return
        scope.launch {
            downloads.observeAll().collect { list ->
                withDownload = list.filter { it.state == DownloadState.DONE }.mapTo(HashSet()) { it.track.uri }
            }
        }
    }

    override suspend fun resolve(source: TrackSource, sourceId: String): ResolvedStream {
        val key = key(source, sourceId)
        val startedAt = clock.nowMs()
        // Quién estaba ya caliente antes de preguntar: si el plan que responde no lo estaba, fue un arranque en frío.
        val warmBefore = warm.toSet()
        watchDownloads()
        // Camino rápido: la dirección ya está resuelta y la canción no tiene descarga (que mandaría sobre la dirección).
        // Sin la base ni el bloqueo: en el teléfono, al cambiar de canción, consultar la base (mientras se guardan el
        // historial y las recomendaciones) y esperar el bloqueo sumaban 200–350 ms a una dirección ya lista.
        readyAddress(source, sourceId)?.let { ready ->
            startup.resolved(source, sourceId, StartupResolution(ready.provider, clock.nowMs() - startedAt, fromCache = true, cold = false))
            return ResolvedStream(ready).also { served[key] = it }
        }
        // Una sola resolución a la vez por canción: la precarga y el reproductor no se pisan.
        return locks[Math.floorMod(key.hashCode(), LOCK_STRIPES)].withLock {
            val track = remoteTracks.get(source, sourceId)
            offline(track)?.let { return@withLock it.also { served[key] = it } }
            urlCache[key]?.takeIf { isFresh(it) }?.let { cached ->
                val resolution = StartupResolution(cached.provider, clock.nowMs() - startedAt, fromCache = true, cold = false)
                startup.resolved(source, sourceId, resolution)
                return@withLock ResolvedStream(cached).also { served[key] = it }
            }
            val candidates = resolveCandidates(
                track?.toRemote() ?: RemoteTrack(source, sourceId, "", "", durationMs = 0),
                skip = recentPlaybackFailures(key),
            )
            // El perfil de calidad elige entre lo que ofrece el plan que respondió (p. ej. FLAC u Opus).
            val best = CandidateSelector.pick(candidates, settings.get().streamQuality, network.isMetered.value) ?: candidates.first()
            urlCache[key] = best
            startup.resolved(
                source,
                sourceId,
                StartupResolution(best.provider, clock.nowMs() - startedAt, fromCache = false, cold = best.provider !in warmBefore),
            )
            ResolvedStream(best).also { served[key] = it }
        }
    }

    override suspend fun open(source: TrackSource, sourceId: String): ResolvedStream {
        // Antes de mirar la dirección: o [upgrade] terminó y suena el FLAC desde el comienzo, o ya no la cambia.
        synchronized(opened) { opened[key(source, sourceId)] = true }
        return resolve(source, sourceId)
    }

    override suspend fun upgrade(items: List<Pair<TrackSource, String>>): List<Pair<TrackSource, String>> =
        items.filter { (source, id) -> upgrade(source, id) }

    private suspend fun upgrade(source: TrackSource, sourceId: String): Boolean {
        val key = key(source, sourceId)
        val pending = urlCache[key]?.codec?.isLossless == false && opened[key] == null && searchedLossless[key] == null
        if (!pending || !wantsLossless(settings.get().streamQuality)) return false
        val track = remoteTracks.get(source, sourceId)?.toRemote() ?: return false
        searchedLossless[key] = true
        val found = lossless.find(track, toDownload = false) ?: return false
        return synchronized(opened) {
            (opened[key] == null).also { if (it) urlCache[key] = found }
        }
    }

    /** Sin pérdida solo en los perfiles que la piden y sin gastar datos móviles. */
    private fun wantsLossless(profile: QualityProfile): Boolean {
        val metered = network.isMetered.value
        val effective = CandidateSelector.effective(profile, metered)
        return network.canStream.value && !metered && (effective == QualityProfile.MAX || effective == QualityProfile.HIGH)
    }

    override suspend fun resolveFor(source: TrackSource, sourceId: String, accept: (StreamCandidate) -> Boolean): ResolvedStream {
        val key = key(source, sourceId)
        return locks[Math.floorMod(key.hashCode(), LOCK_STRIPES)].withLock {
            val track = remoteTracks.get(source, sourceId)
            val downloaded = offline(track)
            if (downloaded != null && accept(downloaded.candidate)) return@withLock downloaded
            val candidates = try {
                resolveCandidates(
                    track?.toRemote() ?: RemoteTrack(source, sourceId, "", "", durationMs = 0),
                    skip = recentPlaybackFailures(key),
                )
            } catch (e: IOException) {
                // Sin red, lo descargado aunque el aparato quizá no lo entienda.
                return@withLock downloaded ?: throw e
            }
            val quality = settings.get().streamQuality
            val metered = network.isMetered.value
            CandidateSelector.pick(candidates.filter(accept), quality, metered)?.let { return@withLock ResolvedStream(it) }
            downloaded ?: ResolvedStream(CandidateSelector.pick(candidates, quality, metered) ?: candidates.first())
        }
    }

    /**
     * Todas las opciones de audio, mejor primero (para descargar se elige la de más calidad).
     * [background] da más tiempo a cada plan: lo usan las descargas, donde nadie está esperando.
     * [skip]: planes cuyo audio ya falló al reproducir esta canción; se pasa directo a los demás (y al Plan D).
     */
    suspend fun resolveCandidates(
        track: RemoteTrack,
        background: Boolean = false,
        skip: Set<ProviderId> = emptySet(),
    ): List<StreamCandidate> {
        if (!network.canStream.value) throw OfflineException()
        val current = settings.get()
        scope.launch { policy.refreshIfStale() }
        val chain = health.order(providersFor(track.source, current).map { it.id }).filterNot { it in skip }
        // Un plan a la vez, esperando a cada uno, como en la versión estable (1.8.6). En la 1.9.0 se lanzaba el siguiente
        // en paralelo si el primero tardaba más de 0,7 s; en el teléfono NewPipe casi siempre tarda más (descifra el
        // reproductor de YouTube), así que ganaban yt-dlp o el cliente de iPhone, cuyas URLs YouTube rechaza (403) al
        // pedirlas desde el teléfono: la canción se quedaba cargando y se saltaba.
        for (id in chain) {
            val provider = providers.getValue(id)
            val found = attempt(provider.id, background) { safeResolve(provider, track, current) }
            if (found.isNullOrEmpty()) continue
            // Al descargar nadie espera: se mira también si la misma grabación está en FLAC y se puede guardar.
            val flac = if (background && wantsLossless(current.downloadQuality)) lossless.find(track, toDownload = true) else null
            return listOfNotNull(flac) + found
        }
        return fallback(track, current, background)
            ?: throw NoStreamException("Ningún plan pudo reproducir ${track.source.key}/${track.sourceId}")
    }

    /** Lo descargado de este proveedor no era la canción: baja su puntaje para que la próxima vez se pruebe otro. */
    fun reportBadContent(provider: ProviderId, reason: String) {
        scope.launch { health.recordFailure(provider, 0, reason) }
    }

    override fun lastServed(source: TrackSource, sourceId: String): ResolvedStream? = served[key(source, sourceId)]

    override fun reportPlaybackFailure(source: TrackSource, sourceId: String, error: String?) {
        val key = key(source, sourceId)
        val failed = urlCache.remove(key) ?: return
        failedPlayback[key] = recentPlaybackFailuresAt(key) + (failed.provider to clock.nowMs())
        scope.launch { health.recordFailure(failed.provider, 0, error ?: "Falló a mitad de canción") }
    }

    private fun recentPlaybackFailures(key: String): Set<ProviderId> = recentPlaybackFailuresAt(key).keys

    /** Pasado [PLAYBACK_FAILURE_MEMORY] el plan vuelve a probarse con esa canción (YouTube cambia seguido). */
    private fun recentPlaybackFailuresAt(key: String): Map<ProviderId, Long> {
        val since = clock.nowMs() - PLAYBACK_FAILURE_MEMORY.inWholeMilliseconds
        return failedPlayback[key].orEmpty().filterValues { it >= since }
    }

    override suspend fun prefetch(items: List<Pair<TrackSource, String>>) {
        items.filter { (source, id) -> source.isRemote && urlCache[key(source, id)]?.let(::isFresh) != true }
            .forEach { (source, id) ->
                try {
                    resolve(source, id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    // Si falla ahora, se reintenta al reproducirla.
                }
            }
    }

    /**
     * Prepara cada plan activo una sola vez (sin red no hace nada). No pasa por [attempt]: un fallo aquí no es del plan
     * (no suma en [ProviderHealth] ni abre su circuito) y la primera canción se resuelve como siempre.
     *
     * Preparar NO marca el plan como "ya respondió": su primera canción conserva el margen de arranque en frío. Lo
     * preparado es solo una parte (medido con LiveWarmupTest: la primera canción aún tarda el doble que las siguientes),
     * y con el límite corto un teléfono lento caería a los planes de respaldo, cuyas direcciones YouTube rechaza.
     */
    override suspend fun prepare() {
        if (!network.canStream.value) return
        val current = settings.get()
        for (provider in providers.values.filter { it.isEnabled(current) && policy.current.allowsProvider(it.id) }) {
            if (!prepared.add(provider.id)) continue
            try {
                withTimeout(PREPARE_TIMEOUT) { provider.prepare() }
            } catch (_: TimeoutCancellationException) {
                // Se colgó: igual que cualquier otro fallo, la canción lo intentará por su cuenta.
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                // Sin red o YouTube cambió: no pasa nada, la canción lo intentará por su cuenta.
            }
        }
    }

    /** La dirección fresca de la caché, solo si se sabe que la canción no tiene descarga. */
    private fun readyAddress(source: TrackSource, sourceId: String): StreamCandidate? {
        val downloaded = withDownload ?: return null
        if (RemoteTrack.remoteUri(source, sourceId) in downloaded) return null
        return urlCache[key(source, sourceId)]?.takeIf { isFresh(it) }
    }

    private suspend fun offline(track: Track?): ResolvedStream? {
        track ?: return null
        val file = downloads.file(track.id) ?: return null
        if (!File(file.path).exists()) return null
        val candidate = StreamCandidate(
            provider = providerForSource(track.source),
            url = File(file.path).toURI().toString(),
            mimeType = file.mimeType,
            bitrateKbps = file.bitrateKbps,
            sampleRateHz = file.sampleRateHz,
            bitDepth = file.bitDepth,
            sizeBytes = file.sizeBytes,
        )
        return ResolvedStream(candidate, isOffline = true)
    }

    /** Plan D: la misma canción en tu biblioteca o en otro catálogo, con título, artista y duración parecidos. */
    private suspend fun fallback(track: RemoteTrack, current: StreamingSettings, background: Boolean): List<StreamCandidate>? {
        if (track.title.isBlank()) return null
        val query = "${track.artist} ${track.title}".trim()
        val started = clock.nowMs()

        val local = try {
            library.search(query).tracks.firstOrNull {
                !it.isRemote &&
                    TrackMatcher.sameSong(track, it.title, it.artist, it.durationMs, tolerance())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            null
        }
        if (local != null) {
            health.recordSuccess(ProviderId.FALLBACK, clock.nowMs() - started, local.quality)
            return listOf(
                StreamCandidate(ProviderId.FALLBACK, local.uri, local.mimeType, local.bitrateKbps, local.sampleRateHz, local.bitDepth),
            )
        }

        // Internet Archive no: son sellos independientes y conciertos (casi nunca tiene la canción) y su búsqueda baja
        // varios discos enteros; con datos pasaba de 3 s y Estado del servicio lo marcaba "Con problemas" (29/11).
        val others = catalogsFor(current).filter { it.id.source != track.source && it.id != ProviderId.ARCHIVE }
        for (provider in others) {
            val match = attempt(provider.id, background) { provider.search(query, FALLBACK_SEARCH_LIMIT) }
                ?.firstOrNull { TrackMatcher.sameSong(track, it.title, it.artist, it.durationMs, tolerance()) }
                ?: continue
            val candidates = attempt(provider.id, background) { safeResolve(provider, match, current) }
            if (!candidates.isNullOrEmpty()) {
                health.recordSuccess(ProviderId.FALLBACK, clock.nowMs() - started, candidates.first().quality)
                return candidates
            }
        }
        health.recordFailure(ProviderId.FALLBACK, clock.nowMs() - started, "Sin otra fuente")
        return null
    }

    /** Un intento con límite de tiempo; registra éxito o fallo. Devuelve null si falló. */
    private suspend fun <T> attempt(provider: ProviderId, background: Boolean, block: suspend () -> T): T? {
        if (!health.tryAcquire(provider)) return null
        val started = clock.nowMs()
        val timeout = when {
            background -> config.backgroundResolveTimeout
            provider !in warm || provider in slow -> config.coldStartTimeout
            else -> config.resolveTimeout
        }
        return try {
            withTimeout(timeout) { block() }.also { result ->
                warm += provider
                slow -= provider
                val quality = (result as? List<*>)?.firstOrNull()?.let { (it as? StreamCandidate)?.quality }
                health.recordSuccess(provider, clock.nowMs() - started, quality)
            }
        } catch (_: TimeoutCancellationException) {
            slow += provider
            health.recordFailure(provider, clock.nowMs() - started, TIMEOUT, network = true)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Cualquier error del proveedor (red, formato, cambios de YouTube) solo lo descarta en este intento.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            if (e is java.io.InterruptedIOException) slow += provider
            health.recordFailure(provider, clock.nowMs() - started, describe(e), network = isNetwork(e))
            null
        }
    }

    /**
     * Solo las URLs que la política permite para ese proveedor; si no queda ninguna, cuenta como fallo. En los planes B y
     * C se comprueba además que la mejor responda ([StreamProbe]): si YouTube la rechaza, el plan falla aquí.
     */
    private suspend fun safeResolve(provider: SourceProvider, track: RemoteTrack, current: StreamingSettings): List<StreamCandidate> =
        provider.resolve(track)
            .filter { UrlPolicy.allows(it.provider, it.url, current, policy.current) }
            .ifEmpty { throw DisallowedUrlException() }
            .also { if (provider.id in StreamProbe.PROBED) probe.check(it.first()) }

    private fun providersFor(source: TrackSource, current: StreamingSettings): List<SourceProvider> =
        providers.values.filter { it.id.source == source && it.isEnabled(current) && policy.current.allowsProvider(it.id) }

    /** Proveedores que también sirven para buscar (uno por fuente basta para el Plan D). */
    private fun catalogsFor(current: StreamingSettings): List<SourceProvider> = providers.values
        .filter { it.id.source != null && it.isEnabled(current) }
        .sortedBy { it.id.ordinal }

    private fun providerForSource(source: TrackSource): ProviderId =
        ProviderId.entries.firstOrNull { it.source == source } ?: ProviderId.FALLBACK

    private fun isFresh(candidate: StreamCandidate): Boolean {
        val expires = candidate.expiresAtMs ?: return true
        return expires - clock.nowMs() > config.renewBeforeExpiry.inWholeMilliseconds
    }

    private fun tolerance(): Long = config.fallbackDurationTolerance.inWholeMilliseconds

    private fun key(source: TrackSource, sourceId: String) = "${source.key}:$sourceId"

    private companion object {
        const val FALLBACK_SEARCH_LIMIT = 5
        const val LOCK_STRIPES = 32

        /** URLs resueltas que se recuerdan (la cola y lo reciente); las más viejas se descartan. */
        const val URL_CACHE_SIZE = 200
        const val TIMEOUT = "Tiempo agotado"

        /** Preparar corre en segundo plano y nadie espera, pero un plan colgado no debe quedarse ahí para siempre. */
        val PREPARE_TIMEOUT = 30.seconds

        /** Cuánto se evita, para una canción, el plan cuyo audio no se pudo reproducir. */
        val PLAYBACK_FAILURE_MEMORY = 30.minutes

        /** Errores de la conexión, no del proveedor: no merecen el bloqueo largo. */
        fun isNetwork(e: Exception): Boolean =
            e is java.io.InterruptedIOException || e is java.net.UnknownHostException || e is java.net.SocketException

        fun describe(e: Exception): String = when (e) {
            is HttpStatusException -> "HTTP ${e.code}"

            is DisallowedUrlException -> e.message.orEmpty()

            is java.net.UnknownHostException -> "Sin red o servidor no encontrado"

            // Un plan bloqueante (NewPipe) cortado por el límite de tiempo se interrumpe así.
            is java.io.InterruptedIOException -> TIMEOUT

            is javax.net.ssl.SSLException -> "Error de TLS"

            else -> e::class.simpleName ?: "Error"
        }
    }
}

internal fun Track.toRemote() = RemoteTrack(
    source = source,
    sourceId = RemoteTrack.parseUri(uri)?.second ?: uri.substringAfterLast('/'),
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    artworkUrl = artworkUri,
    genre = genre,
)

/** LRU mínimo y seguro entre hilos (el reproductor resuelve en su hilo de carga). */
internal class LruCache<K, V>(private val maxSize: Int) {
    private val map = object : LinkedHashMap<K, V>(maxSize, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > maxSize
    }

    @Synchronized operator fun get(key: K): V? = map[key]

    @Synchronized operator fun set(key: K, value: V) {
        map[key] = value
    }

    @Synchronized fun remove(key: K): V? = map.remove(key)

    private companion object {
        const val LOAD_FACTOR = 0.75f
    }
}
