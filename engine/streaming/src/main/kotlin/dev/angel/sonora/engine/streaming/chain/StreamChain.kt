package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.model.CandidateSelector
import dev.angel.sonora.core.domain.model.ProviderId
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
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.engine.streaming.di.StreamingScope
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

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
) : StreamResolver {

    private val providers: Map<ProviderId, SourceProvider> = providers.associateBy { it.id }
    private val urlCache = LruCache<String, StreamCandidate>(URL_CACHE_SIZE)

    /** Lo que se entregó por canción (incluidas descargas), para el indicador de calidad. */
    private val served = LruCache<String, ResolvedStream>(URL_CACHE_SIZE)

    /** Bloqueos repartidos por clave: memoria fija aunque se escuchen miles de canciones. */
    private val locks = Array(LOCK_STRIPES) { Mutex() }

    /** Planes que ya respondieron en este proceso; los demás tienen el margen de arranque en frío. */
    private val warm: MutableSet<ProviderId> = ConcurrentHashMap.newKeySet()

    override suspend fun resolve(source: TrackSource, sourceId: String): ResolvedStream {
        val key = key(source, sourceId)
        // Una sola resolución a la vez por canción: la precarga y el reproductor no se pisan.
        return locks[Math.floorMod(key.hashCode(), LOCK_STRIPES)].withLock {
            val track = remoteTracks.get(source, sourceId)
            offline(track)?.let { return@withLock it.also { served[key] = it } }
            urlCache[key]?.takeIf { isFresh(it) }?.let { return@withLock ResolvedStream(it).also { served[key] = it } }
            val candidates = resolveCandidates(track?.toRemote() ?: RemoteTrack(source, sourceId, "", "", durationMs = 0))
            // El perfil de calidad elige entre lo que ofrece el plan que respondió (p. ej. FLAC u Opus).
            val best = CandidateSelector.pick(candidates, settings.get().streamQuality, network.isMetered.value) ?: candidates.first()
            urlCache[key] = best
            ResolvedStream(best).also { served[key] = it }
        }
    }

    /**
     * Todas las opciones de audio, mejor primero (para descargar se elige la de más calidad).
     * [background] da más tiempo a cada plan: lo usan las descargas, donde nadie está esperando.
     */
    suspend fun resolveCandidates(track: RemoteTrack, background: Boolean = false): List<StreamCandidate> {
        if (!network.canStream.value) throw OfflineException()
        val current = settings.get()
        scope.launch { policy.refreshIfStale() }
        val chain = health.order(providersFor(track.source, current).map { it.id })
        if (background) {
            // Descargas: nadie espera, así que se prueba un plan a la vez sin gastar peticiones de más.
            for (id in chain) {
                val provider = providers.getValue(id)
                attempt(provider.id, true) { safeResolve(provider, track, current) }?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        } else {
            hedged(chain, track, current)?.let { return it }
        }
        return fallback(track, current, background)
            ?: throw NoStreamException("Ningún plan pudo reproducir ${track.source.key}/${track.sourceId}")
    }

    /**
     * Petición cubierta: arranca el plan con mejor puntaje y, si no contesta en [ResilienceConfig.hedgeDelay]
     * (o falla), lanza el siguiente en paralelo. Gana el primero que entregue audio y los demás se cancelan.
     * Así el tiempo hasta que suena es el del plan más rápido, no la suma de los límites de los lentos.
     */
    private suspend fun hedged(chain: List<ProviderId>, track: RemoteTrack, current: StreamingSettings): List<StreamCandidate>? {
        if (chain.isEmpty()) return null
        return coroutineScope {
            val results = Channel<List<StreamCandidate>?>(Channel.UNLIMITED)
            var launched = 0
            var finished = 0
            fun launchNext() {
                val provider = providers.getValue(chain[launched++])
                launch {
                    results.send(attempt(provider.id, false) { safeResolve(provider, track, current) }?.takeIf { it.isNotEmpty() })
                }
            }
            launchNext()
            var answer: List<StreamCandidate>? = null
            while (answer == null && (finished < launched || launched < chain.size)) {
                if (finished == launched) {
                    launchNext()
                    continue
                }
                val received = if (launched < chain.size) {
                    withTimeoutOrNull(config.hedgeDelay) { Received(results.receive()) }
                } else {
                    Received(results.receive())
                }
                if (received == null) {
                    launchNext()
                } else {
                    finished++
                    answer = received.candidates
                }
            }
            coroutineContext.cancelChildren()
            answer
        }
    }

    private class Received(val candidates: List<StreamCandidate>?)

    /** Lo descargado de este proveedor no era la canción: baja su puntaje para que la próxima vez se pruebe otro. */
    fun reportBadContent(provider: ProviderId, reason: String) {
        scope.launch { health.recordFailure(provider, 0, reason) }
    }

    override fun lastServed(source: TrackSource, sourceId: String): ResolvedStream? = served[key(source, sourceId)]

    override fun reportPlaybackFailure(source: TrackSource, sourceId: String, error: String?) {
        val failed = urlCache.remove(key(source, sourceId)) ?: return
        scope.launch { health.recordFailure(failed.provider, 0, error ?: "Falló a mitad de canción") }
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

        val others = catalogsFor(current).filter { it.id.source != track.source }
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
            provider !in warm -> config.coldStartTimeout
            else -> config.resolveTimeout
        }
        return try {
            withTimeout(timeout) { block() }.also { result ->
                warm += provider
                val quality = (result as? List<*>)?.firstOrNull()?.let { (it as? StreamCandidate)?.quality }
                health.recordSuccess(provider, clock.nowMs() - started, quality)
            }
        } catch (_: TimeoutCancellationException) {
            health.recordFailure(provider, clock.nowMs() - started, TIMEOUT)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Cualquier error del proveedor (red, formato, cambios de YouTube) solo lo descarta en este intento.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            health.recordFailure(provider, clock.nowMs() - started, describe(e))
            null
        }
    }

    /** Solo las URLs que la política permite para ese proveedor; si no queda ninguna, cuenta como fallo. */
    private suspend fun safeResolve(provider: SourceProvider, track: RemoteTrack, current: StreamingSettings): List<StreamCandidate> =
        provider.resolve(track)
            .filter { UrlPolicy.allows(it.provider, it.url, current, policy.current) }
            .ifEmpty { throw DisallowedUrlException() }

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
