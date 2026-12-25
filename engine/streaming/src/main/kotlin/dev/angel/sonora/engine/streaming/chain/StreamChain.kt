package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.ErrorReason
import dev.angel.sonora.core.domain.diagnostics.ExplainedError
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.model.CandidateSelector
import dev.angel.sonora.core.domain.model.DownloadState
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
import dev.angel.sonora.core.domain.streaming.NoSourceLeft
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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Ningún plan pudo entregar audio para la canción. */
open class NoStreamException(message: String) :
    IOException(message),
    NoSourceLeft,
    ExplainedError {
    override val reason: ErrorReason get() = ErrorReason.NO_SOURCE_LEFT
}

/** El proveedor devolvió URLs fuera de sus dominios permitidos (ver [UrlPolicy]). */
class DisallowedUrlException : IOException("URL no permitida")

/** Sin red (o en "Solo descargadas"): ni se intenta, y no cuenta como fallo de ningún proveedor. */
class OfflineException : NoStreamException("Sin conexión") {
    override val reason: ErrorReason get() = ErrorReason.NO_INTERNET
}

/**
 * La canción no se puede ver (borrada, bloqueada en el país, solo para mayores, de pago): es cosa de la canción, no del
 * plan. No cuenta como fallo del plan: antes, tres canciones así seguidas (pasa en mixes y radios) bloqueaban NewPipe
 * 15 minutos y todas las demás canciones iban a los planes lentos.
 */
class SongUnavailableException(message: String, cause: Throwable? = null) :
    IOException(message, cause),
    ExplainedError {
    override val reason: ErrorReason get() = ErrorReason.SONG_UNAVAILABLE
}

/**
 * Cadena de respaldo (ADR 0007): Plan 0 (descarga) → caché de URLs → proveedores de la fuente en orden fijo
 * (para YouTube: directo, NewPipe y servidores públicos; ver [PLAYBACK_PREFERENCE]) → Plan D (la misma canción en otra subida
 * de YouTube o en otra fuente).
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
) : StreamResolver {

    private val providers: Map<ProviderId, SourceProvider> = providers.associateBy { it.id }
    private val urlCache = LruCache<String, StreamCandidate>(URL_CACHE_SIZE)

    init {
        // Las direcciones de YouTube van atadas a la conexión con que se pidieron: pedidas con datos y usadas en Wi-Fi
        // (o al revés) YouTube responde 403. Al cambiar de red se piden de nuevo. La primera es la red de ahora.
        scope.launch {
            network.networkChanges.drop(1).collect {
                urlCache.clear()
                // Otra red, otra suerte: lo que YouTube rechazaba en esta puede servir en la nueva.
                rejected.clear()
            }
        }
    }

    /**
     * Planes cuyas direcciones YouTube rechazó (HTTP 4xx) ya sonando, con la canción y la hora. En algunas redes o
     * teléfonos YouTube rechaza TODAS las de un plan (registro del 19/12: NewPipe e iPhone con 403 en cada canción, solo
     * los servidores públicos servían): resolver le sale bien, así que su interruptor nunca se abría y cada canción perdía
     * 3–11 s probándolos antes de llegar al que sirve. Con [DEMOTE_SONGS] canciones distintas rechazadas en
     * [DEMOTE_WINDOW], el plan pasa al final del orden por [DEMOTE_FOR] (o hasta cambiar de red); sigue de respaldo.
     */
    private val rejected = ConcurrentHashMap<ProviderId, List<Pair<String, Long>>>()

    /** Planes al final del orden ahora mismo (ver [rejected]). */
    private fun demoted(): Set<ProviderId> {
        val now = clock.nowMs()
        return rejected.filterValues { failures ->
            val last = failures.maxOfOrNull { it.second } ?: return@filterValues false
            val recent = failures.filter { last - it.second <= DEMOTE_WINDOW.inWholeMilliseconds }
            recent.map { it.first }.distinct().size >= DEMOTE_SONGS && now - last <= DEMOTE_FOR.inWholeMilliseconds
        }.keys
    }

    private fun recordRejected(provider: ProviderId, key: String) {
        val now = clock.nowMs()
        rejected.compute(provider) { _, old ->
            (old.orEmpty() + (key to now)).filter { now - it.second <= DEMOTE_FOR.inWholeMilliseconds }.takeLast(DEMOTE_KEEP)
        }
    }

    /** Lo que se entregó por canción (incluidas descargas), para el indicador de calidad. */
    private val served = LruCache<String, ResolvedStream>(URL_CACHE_SIZE)

    /**
     * Planes cuyo audio no se pudo reproducir para cada canción (p. ej. YouTube contestó 403 a la URL que dieron), con
     * la hora del fallo. Resolver sí les sale bien, así que su puntaje casi no baja: sin esto el reintento le volvía a
     * pedir la canción al mismo plan, recibía otra URL igual de rechazada y terminaba saltando a la siguiente.
     */
    private val failedPlayback = LruCache<String, Map<ProviderId, Long>>(URL_CACHE_SIZE)

    /** Bloqueos repartidos por clave: memoria fija aunque se escuchen miles de canciones. */
    private val locks = Array(LOCK_STRIPES) { Mutex() }

    /** Planes que ya respondieron en este proceso; los demás tienen el margen de arranque en frío. */
    private val warm: MutableSet<ProviderId> = ConcurrentHashMap.newKeySet()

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
            downloads.observeAll().keepTrying().collect { list ->
                withDownload = list.filter { it.state == DownloadState.DONE }.mapTo(HashSet()) { it.track.uri }
            }
        }
    }

    override suspend fun resolve(source: TrackSource, sourceId: String): ResolvedStream = resolveStream(source, sourceId, Wait.PLAYING)

    private suspend fun resolveStream(source: TrackSource, sourceId: String, wait: Wait): ResolvedStream {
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
        return oneAtATime(key, wait) {
            val track = remoteTracks.get(source, sourceId)
            offline(track)?.let { return@oneAtATime it.also { served[key] = it } }
            urlCache[key]?.takeIf { isFresh(it) }?.let { cached ->
                val resolution = StartupResolution(cached.provider, clock.nowMs() - startedAt, fromCache = true, cold = false)
                startup.resolved(source, sourceId, resolution)
                return@oneAtATime ResolvedStream(cached).also { served[key] = it }
            }
            val candidates = candidatesFor(
                track?.toRemote() ?: RemoteTrack(source, sourceId, "", "", durationMs = 0),
                wait,
                skip = recentPlaybackFailures(key),
            )
            // El perfil de calidad elige entre lo que ofrece el plan que respondió (p. ej. FLAC u Opus).
            // Si mientras tanto otra petición de esta canción ya entregó una dirección, esa manda: puede estar sonando.
            val best = urlCache[key]?.takeIf { isFresh(it) }
                ?: CandidateSelector.pick(candidates, settings.get().streamQuality, network.isMetered.value)
                ?: candidates.first()
            urlCache[key] = best
            startup.resolved(
                source,
                sourceId,
                StartupResolution(best.provider, clock.nowMs() - startedAt, fromCache = false, cold = best.provider !in warmBefore),
            )
            ResolvedStream(best).also { served[key] = it }
        }
    }

    /**
     * Una sola resolución a la vez por canción: la precarga y el reproductor no se pisan. La que se tocó
     * ([Wait.PLAYING]) no le espera a la precarga más de [ResilienceConfig.resolveTimeout] (3 s) y luego se pide por su
     * cuenta: la precarga va plan por plan con hasta 10 s cada uno, y con una conexión colgada la canción que tocabas
     * tardaba 24 s en sonar (prueba del 24/12).
     */
    private suspend fun <T> oneAtATime(key: String, wait: Wait, block: suspend () -> T): T {
        val lock = locks[Math.floorMod(key.hashCode(), LOCK_STRIPES)]
        if (wait != Wait.PLAYING) return lock.withLock { block() }
        var locked = false
        try {
            withTimeoutOrNull(config.resolveTimeout) {
                lock.lock()
                locked = true
            }
            return block()
        } finally {
            if (locked) lock.unlock()
        }
    }

    override suspend fun resolveFor(source: TrackSource, sourceId: String, accept: (StreamCandidate) -> Boolean): ResolvedStream {
        val key = key(source, sourceId)
        return oneAtATime(key, Wait.PLAYING) {
            val track = remoteTracks.get(source, sourceId)
            val downloaded = offline(track)
            if (downloaded != null && accept(downloaded.candidate)) return@oneAtATime downloaded
            val candidates = try {
                resolveCandidates(
                    track?.toRemote() ?: RemoteTrack(source, sourceId, "", "", durationMs = 0),
                    skip = recentPlaybackFailures(key),
                )
            } catch (e: IOException) {
                // Sin red, lo descargado aunque el aparato quizá no lo entienda.
                return@oneAtATime downloaded ?: throw e
            }
            val quality = settings.get().streamQuality
            val metered = network.isMetered.value
            CandidateSelector.pick(candidates.filter(accept), quality, metered)?.let { return@oneAtATime ResolvedStream(it) }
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
    ): List<StreamCandidate> = candidatesFor(track, if (background) Wait.BACKGROUND else Wait.PLAYING, skip)

    /**
     * Las opciones de [track] en un formato concreto ([accept]), para descargar justo el que se eligió: se pregunta a cada
     * plan de su fuente hasta que uno lo tenga. No basta con el primero que contesta ([resolveCandidates]): YouTube directo
     * va antes y solo da AAC, así que lo elegido en Opus se bajaba en AAC. Vacía si ninguno lo dio; no se busca en otra
     * subida ni en otro catálogo, porque se eligió esa versión.
     */
    suspend fun resolveFormat(
        track: RemoteTrack,
        skip: Set<ProviderId> = emptySet(),
        accept: (StreamCandidate) -> Boolean,
    ): List<StreamCandidate> {
        if (!network.canStream.value) throw OfflineException()
        val current = settings.get()
        scope.launch { policy.refreshIfStale() }
        return playbackOrder(providersFor(track.source, current).map { it.id }).filterNot { it in skip }.firstNotNullOfOrNull { id ->
            attempt(id, Wait.BACKGROUND) { safeResolve(providers.getValue(id), track, current) }?.filter(accept)?.ifEmpty { null }
        }.orEmpty()
    }

    private suspend fun candidatesFor(track: RemoteTrack, wait: Wait, skip: Set<ProviderId>): List<StreamCandidate> {
        if (!network.canStream.value) throw OfflineException()
        val current = settings.get()
        scope.launch { policy.refreshIfStale() }
        val chain = playbackOrder(providersFor(track.source, current).map { it.id }).filterNot { it in skip }
        val found = if (wait == Wait.PLAYING) {
            firstToAnswer(chain, track, current)
        } else {
            chain.firstNotNullOfOrNull { id -> attempt(id, wait) { safeResolve(providers.getValue(id), track, current) }?.ifEmpty { null } }
        }
        return found
            ?: fallback(track, current, wait)
            ?: throw NoStreamException("Ningún plan pudo reproducir ${track.source.key}/${track.sourceId}")
    }

    /**
     * La que suena: se le pide al primer plan y, si a los [ResilienceConfig.resolveTimeout] (3 s) no contestó, también al
     * siguiente, SIN soltar al primero (cada uno tiene hasta [ResilienceConfig.coldStartTimeout]); gana el primero que
     * entregue audio. Si uno falla, entra el siguiente en ese momento.
     *
     * Antes se cortaba al primero a los 3 s y se empezaba de cero con el siguiente: en un teléfono lento (NewPipe descifra
     * el reproductor de YouTube con JavaScript) eso tiraba a la basura el trabajo casi hecho, la canción caía al servidor
     * público (2–6 s) y cada tiempo agotado bajaba el puntaje de NewPipe hasta que los planes sin historial le pasaban
     * por delante. Correr los respaldos en paralelo ya no da direcciones rechazadas: las de los planes B y C se comprueban
     * antes de entregarse ([StreamProbe]); y como se espera 3 s, a NewPipe (0,3–2 s) casi nunca se le compite.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun firstToAnswer(chain: List<ProviderId>, track: RemoteTrack, current: StreamingSettings): List<StreamCandidate>? =
        coroutineScope {
            val answers = Channel<List<StreamCandidate>>(Channel.UNLIMITED)
            val pending = chain.iterator()
            var running = 0
            fun askNext() {
                if (!pending.hasNext()) return
                val id = pending.next()
                running++
                launch { answers.send(attempt(id, Wait.PLAYING) { safeResolve(providers.getValue(id), track, current) }.orEmpty()) }
            }
            askNext()
            var winner: List<StreamCandidate>? = null
            while (running > 0 && winner == null) {
                // select y no withTimeoutOrNull: ese puede perder la respuesta que llega justo al cumplirse el tiempo, y
                // con la última perdida se quedaba esperando para siempre.
                val answer = select {
                    answers.onReceive { it }
                    onTimeout(config.resolveTimeout) { null }
                }
                when {
                    // Nadie contestó a tiempo: se suma el siguiente plan y se sigue esperando a todos.
                    answer == null -> askNext()

                    answer.isEmpty() -> {
                        running--
                        askNext()
                    }

                    else -> winner = answer
                }
            }
            // Los que siguen trabajando se cancelan: no es un fallo suyo y no se anota.
            coroutineContext.cancelChildren()
            winner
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
        if (error?.contains(REJECTED_PLAYBACK_ERROR) == true) recordRejected(failed.provider, key)
        // Un corte de la red del teléfono (datos que van y vienen) no es culpa del plan: bloqueo corto, no de 15 min.
        val network = error?.contains(NETWORK_PLAYBACK_ERROR) == true
        scope.launch { health.recordFailure(failed.provider, 0, error ?: "Falló a mitad de canción", network = network) }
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
                    resolveStream(source, id, Wait.AHEAD)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    // Si falla ahora, se reintenta al reproducirla.
                    Faults.note(ErrorCode.PLAY_PREPARE_NEXT, e)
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
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // Sin red o YouTube cambió: no pasa nada, la canción lo intentará por su cuenta.
                Faults.note(ErrorCode.SOURCE_YOUTUBE, e)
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

    /**
     * La misma canción en otra subida de su fuente (el video oficial, el audio del disco…): la de un id borrado, bloqueado
     * en el país o rechazado suele estar bien en otro. La búsqueda no cuenta para el puntaje del plan: si le salía bien
     * cerraba el interruptor de uno que no entrega audio.
     */
    private suspend fun otherUpload(track: RemoteTrack, query: String, current: StreamingSettings, wait: Wait): List<StreamCandidate>? {
        val plans = playbackOrder(providersFor(track.source, current).map { it.id })
        val searcher = plans.map(providers::getValue).firstOrNull { it.canSearch } ?: return null
        val found = try {
            withTimeoutOrNull(fallbackLimit(searcher.id, wait)) { searcher.search(query, FALLBACK_SEARCH_LIMIT) }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Cualquier error al buscar solo descarta este camino: siguen los otros catálogos.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.PLAY_OTHER_UPLOAD, e)
            return null
        }
        val other = found.firstOrNull {
            it.sourceId != track.sourceId && TrackMatcher.sameSong(track, it.title, it.artist, it.durationMs, tolerance())
        } ?: return null
        return firstToAnswer(plans, other, current)
    }

    /**
     * Plan D: la misma canción en tu biblioteca, en otra subida de su fuente o en otro catálogo, con título, artista y
     * duración parecidos.
     */
    private suspend fun fallback(track: RemoteTrack, current: StreamingSettings, wait: Wait): List<StreamCandidate>? {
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
        } catch (e: IOException) {
            Faults.note(ErrorCode.PLAY_OTHER_UPLOAD, e)
            null
        }
        if (local != null) {
            health.recordSuccess(ProviderId.FALLBACK, clock.nowMs() - started, local.quality)
            return listOf(
                StreamCandidate(ProviderId.FALLBACK, local.uri, local.mimeType, local.bitrateKbps, local.sampleRateHz, local.bitDepth),
            )
        }

        otherUpload(track, query, current, wait)?.let { candidates ->
            health.recordSuccess(ProviderId.FALLBACK, clock.nowMs() - started, candidates.first().quality)
            return candidates
        }

        // Internet Archive no: son sellos independientes y conciertos (casi nunca tiene la canción) y su búsqueda baja
        // varios discos enteros; con datos pasaba de 3 s y Estado del servicio lo marcaba "Con problemas" (29/11).
        val others = catalogsFor(current).filter {
            it.id.source != track.source && it.id != ProviderId.ARCHIVE &&
                it.id != ProviderId.KHINSIDER
        }
        for (provider in others) {
            val match = attempt(provider.id, wait, fallbackLimit(provider.id, wait)) { provider.search(query, FALLBACK_SEARCH_LIMIT) }
                ?.firstOrNull { TrackMatcher.sameSong(track, it.title, it.artist, it.durationMs, tolerance()) }
                ?: continue
            val candidates = attempt(provider.id, wait, fallbackLimit(provider.id, wait)) { safeResolve(provider, match, current) }
            if (!candidates.isNullOrEmpty()) {
                health.recordSuccess(ProviderId.FALLBACK, clock.nowMs() - started, candidates.first().quality)
                return candidates
            }
        }
        health.recordFailure(ProviderId.FALLBACK, clock.nowMs() - started, "Sin otra fuente")
        return null
    }

    /**
     * Un intento con límite de tiempo; registra éxito o fallo. Devuelve null si falló.
     *
     * No se anotan como fallo del plan: una canción que no se puede ver ([SongUnavailableException]), ni el tiempo
     * agotado o el corte de red de una que solo se dejaba lista por adelantado: en un teléfono con red lenta, la precarga
     * de Inicio (varias canciones al abrir) abría el interruptor de NewPipe y la canción que tocabas ya no lo usaba.
     */
    private suspend fun <T> attempt(
        provider: ProviderId,
        wait: Wait,
        timeout: Duration = limitFor(provider, wait),
        block: suspend () -> T,
    ): T? {
        if (!health.tryAcquire(provider)) return null
        val started = clock.nowMs()
        return try {
            withTimeout(timeout) { block() }.also { result ->
                warm += provider
                val quality = (result as? List<*>)?.firstOrNull()?.let { (it as? StreamCandidate)?.quality }
                health.recordSuccess(provider, clock.nowMs() - started, quality)
            }
        } catch (_: TimeoutCancellationException) {
            if (wait != Wait.AHEAD) health.recordFailure(provider, clock.nowMs() - started, TIMEOUT, network = true)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Cualquier error del proveedor (red, formato, cambios de YouTube) solo lo descarta en este intento.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            val blameless = e is SongUnavailableException || (wait == Wait.AHEAD && isNetwork(e))
            if (!blameless) health.recordFailure(provider, clock.nowMs() - started, describe(e), network = isNetwork(e))
            null
        } finally {
            withContext(NonCancellable) { health.release(provider) }
        }
    }

    private fun limitFor(provider: ProviderId, wait: Wait): Duration = when (wait) {
        // El catálogo FLAC da varias vueltas para abrir un archivo: al buscar se le esperan 30 s y al bajar se le cortaba a
        // los 20, así que la canción aparecía y luego no se podía descargar.
        Wait.BACKGROUND -> maxOf(config.backgroundResolveTimeout, providers[provider]?.searchTimeout ?: Duration.ZERO)

        Wait.AHEAD -> config.prefetchResolveTimeout

        // A la que suena se le pasa otro plan a los 3 s (firstToAnswer), pero este sigue con su margen completo.
        Wait.PLAYING -> config.coldStartTimeout
    }

    /** Plan D, uno tras otro: para la que suena, 3 s a cada catálogo que ya respondió (10 s la primera vez). */
    private fun fallbackLimit(provider: ProviderId, wait: Wait): Duration =
        if (wait == Wait.PLAYING && provider in warm) config.resolveTimeout else limitFor(provider, wait)

    /**
     * Solo las URLs que la política permite para ese proveedor; si no queda ninguna, cuenta como fallo. En los de YouTube
     * se comprueba además que la mejor responda ([StreamProbe]): si la rechaza, el plan falla aquí.
     */
    private suspend fun safeResolve(provider: SourceProvider, track: RemoteTrack, current: StreamingSettings): List<StreamCandidate> =
        provider.resolve(track)
            .filter { UrlPolicy.allows(it.provider, it.url, current, policy.current) }
            .ifEmpty { throw DisallowedUrlException() }
            .also { if (provider.id in StreamProbe.PROBED) probe.check(it.first()) }

    /**
     * Orden fijo, el mismo en todos los teléfonos ([PLAYBACK_PREFERENCE]). Antes salía del puntaje de las últimas 24 h, y en
     * un teléfono lento los planes que nunca se habían probado quedaban por delante de uno que funcionaba pero tardaba. Un
     * plan roto lo salta su interruptor (3 fallos seguidos).
     */
    private fun playbackOrder(ids: List<ProviderId>): List<ProviderId> {
        val demoted = demoted()
        return ids.sortedWith(
            compareBy<ProviderId> { it in demoted }
                .thenBy { PLAYBACK_PREFERENCE.indexOf(it).takeIf { i -> i >= 0 } ?: PLAYBACK_PREFERENCE.size }
                .thenBy { it.ordinal },
        )
    }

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

        /** Los errores del reproductor por la red ("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED" / "_TIMEOUT"). */
        const val NETWORK_PLAYBACK_ERROR = "NETWORK_CONNECTION"

        /** El servidor rechazó la dirección ("ERROR_CODE_IO_BAD_HTTP_STATUS", casi siempre 403 de YouTube). */
        const val REJECTED_PLAYBACK_ERROR = "BAD_HTTP_STATUS"

        /** Canciones distintas rechazadas para mandar un plan al final, y en cuánto tiempo. */
        const val DEMOTE_SONGS = 2
        val DEMOTE_WINDOW = 30.minutes

        /** Cuánto se queda al final desde su último rechazo (o hasta cambiar de red). */
        val DEMOTE_FOR = 60.minutes

        /** Rechazos que se recuerdan por plan. */
        const val DEMOTE_KEEP = 8

        /**
         * YouTube directo, luego NewPipe y al final yt-dlp. Desde el 22/12/2026 el directo usa el cliente IOS_PRODUCER, que no
         * pide "poToken"; al de NewPipe (visionOS) YouTube se lo exige por ratos y cortaba canciones con 403 a los segundos.
         * yt-dlp sin servidor propio son servidores públicos: 1–6 s.
         */
        val PLAYBACK_PREFERENCE = listOf(ProviderId.INNERTUBE, ProviderId.NEWPIPE, ProviderId.YTDLP)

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

    @Synchronized fun clear() = map.clear()

    private companion object {
        const val LOAD_FACTOR = 0.75f
    }
}

/** Cuánto se le espera a cada plan: la que suena, una que se deja lista por adelantado, o una descarga. */
private enum class Wait { PLAYING, AHEAD, BACKGROUND }
