package dev.angel.sonora.ui

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.RepeatMode
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.streaming.Downloader
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Mixes infinitos: mientras suena un mix del recomendador, cuando quedan pocas canciones por delante se piden más
 * (radio a partir de lo que se está escuchando, que el recomendador ya pondera con lo que saltaste o terminaste) y
 * se agregan al final de la misma cola. Así un mix nunca se acaba en 10 o 25 canciones.
 *
 * "Descargar el mix": una lista infinita no se puede bajar entera, así que se descargan las próximas
 * [DOWNLOAD_AHEAD] canciones (alargando el mix lo necesario). Es lo que hacen las apps de streaming con
 * "descargar mix": un bloque fijo que se puede volver a pedir cuando se escuchó.
 */
@Singleton
class InfiniteMix @Inject constructor(
    private val playback: PlaybackController,
    private val recommender: Recommender,
    private val library: LibraryRepository,
    private val downloader: Downloader,
) {
    // Las llamadas al reproductor van en el hilo principal (lo exige Media3).
    private val scope = backgroundScope(Dispatchers.Main.immediate)
    private val lock = Mutex()
    private var watcher: Job? = null

    /** Semillas que ya no dieron nada nuevo: no se reintentan en bucle con la misma canción. */
    private val exhausted = HashSet<TrackId>()

    fun start() {
        if (watcher != null) return
        watcher = playback.state
            .map { it.toSnapshot() }
            .distinctUntilChanged()
            .onEach { snapshot -> if (snapshot.needsMore) scope.launch { extend(snapshot.seed ?: return@launch, BATCH) } }
            .launchIn(scope)
    }

    /**
     * Descarga las próximas [DOWNLOAD_AHEAD] canciones del mix. [tracks] es el mix tal como se ve en Inicio (sin
     * reproducir): se alarga con radios de sus propias canciones hasta juntar el bloque.
     */
    fun downloadMix(tracks: List<Track>, onQueued: (Int) -> Unit = {}) {
        scope.launch {
            val block = LinkedHashMap<TrackId, Track>()
            tracks.forEach { block[it.id] = it }
            val used = HashSet<TrackId>()
            var rounds = 0
            while (block.size < DOWNLOAD_AHEAD && rounds++ < MAX_ROUNDS) {
                // Cada ronda parte de las últimas canciones juntadas: el mix sigue su propio rumbo, como al escucharlo.
                val seeds = block.values.reversed().filterNot { it.id in used }.take(SEEDS_PER_ROUND)
                if (seeds.isEmpty()) break
                seeds.forEach { seed ->
                    used += seed.id
                    radioFrom(seed).filterNot { it.id in block }.forEach { block[it.id] = it }
                }
            }
            val pending = block.values.take(DOWNLOAD_AHEAD).filter { it.isRemote && !it.downloaded }
            if (pending.isNotEmpty()) downloader.enqueue(pending)
            onQueued(pending.size)
        }
    }

    /** "Descargar las próximas 50" desde la cola: alarga el mix que suena y descarga lo que viene. */
    fun downloadUpNext(onQueued: (Int) -> Unit = {}) {
        scope.launch {
            val state = playback.state.value
            val current = state.current
            if (current == null) {
                onQueued(0)
                return@launch
            }
            var upcoming = state.queue.drop(state.currentIndex + 1).size
            if (current.recommended) {
                var seed: TrackId? = state.queue.lastOrNull()?.trackId
                var rounds = 0
                while (upcoming < DOWNLOAD_AHEAD && seed != null && rounds++ < MAX_ROUNDS) {
                    val added = extend(seed, DOWNLOAD_AHEAD - upcoming)
                    if (added.isEmpty()) break
                    upcoming += added.size
                    seed = added.last().id
                }
            }
            val latest = playback.state.value
            val ids = latest.queue.drop(latest.currentIndex).take(DOWNLOAD_AHEAD).map { it.trackId }
            val pending = library.getTracks(ids).filter { it.isRemote && !it.downloaded }
            if (pending.isNotEmpty()) downloader.enqueue(pending)
            onQueued(pending.size)
        }
    }

    /** Pide una radio a partir de [seedId] y agrega al final lo que aún no está en la cola. */
    private suspend fun extend(seedId: TrackId, count: Int): List<Track> = lock.withLock {
        if (seedId in exhausted) return@withLock emptyList()
        val seed = library.getTracks(listOf(seedId)).firstOrNull() ?: return@withLock emptyList()
        val inQueue = playback.state.value.queue.mapTo(HashSet()) { it.trackId }
        val fresh = radioFrom(seed).filterNot { it.id in inQueue }.distinctBy { it.id }.take(count)
        if (fresh.isEmpty()) {
            exhausted += seedId
        } else {
            playback.appendRecommended(fresh)
        }
        fresh
    }

    private suspend fun radioFrom(seed: Track): List<Track> = try {
        recommender.radio(seed).tracks.filterNot { it.id == seed.id }
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.PLAY_RADIO, e)
        emptyList()
    }

    /** Lo único que importa de la cola para decidir si alargarla. */
    private data class Snapshot(val needsMore: Boolean, val seed: TrackId?)

    private fun PlaybackState.toSnapshot(): Snapshot {
        val item = current ?: return Snapshot(false, null)
        val ahead = queue.size - currentIndex - 1
        // Con "repetir" la cola ya es infinita a su manera; solo se alarga un mix del recomendador.
        val needsMore = item.recommended && repeatMode == RepeatMode.OFF && ahead < LOW_WATER
        // La semilla es lo que se está escuchando ahora: si llegaste hasta aquí, es de lo que quieres más.
        return Snapshot(needsMore, item.trackId.takeIf { needsMore })
    }

    private companion object {
        /** Con menos canciones por delante que esto, se piden más. */
        const val LOW_WATER = 5
        const val BATCH = 15
        const val DOWNLOAD_AHEAD = 50
        const val SEEDS_PER_ROUND = 3
        const val MAX_ROUNDS = 6
    }
}
