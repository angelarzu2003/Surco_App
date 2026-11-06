package dev.angel.sonora.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.recommendation.GenreDiscovery
import dev.angel.sonora.core.domain.repository.LibraryRepository
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class QueueFilter { ALL, KNOWN, DISCOVER }

/** "Música por descubrir": lo que se va trayendo al bajar. [end] = ya no hay más (o no hay red). */
data class DiscoverList(val tracks: List<Track> = emptyList(), val loading: Boolean = false, val end: Boolean = false)

/** Las canciones de la cola con sus datos: cuáles ya conoces y cuáles faltan por descargar. */
data class QueueTracks(val tracks: List<Track> = emptyList(), val known: Set<TrackId> = emptySet()) {
    /** Las de internet sin descargar: "Descargar" las baja y "Guardar" las guarda sin bajarlas. */
    val notDownloaded: List<Track> get() = tracks.filter { it.isRemote && !it.downloaded }
}

/**
 * La lista dentro del reproductor (ADR 0032). "Música conocida" es lo que ya escuchaste o tienes (del teléfono,
 * descargado o con Me gusta). "Por descubrir" ya no filtra la cola (con una lista del teléfono salía lo mismo): trae
 * música en línea del mismo género que la cola ([GenreDiscovery]) y carga más al bajar.
 */
@HiltViewModel
class QueueViewModel @Inject constructor(
    private val controller: PlaybackController,
    private val library: LibraryRepository,
    private val discovery: GenreDiscovery,
) : ViewModel() {

    private val _filter = MutableStateFlow(QueueFilter.ALL)
    val filter: StateFlow<QueueFilter> = _filter.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val tracks: StateFlow<QueueTracks> = controller.state
        .map { state -> state.queue.map { it.trackId }.distinct() }
        .distinctUntilChanged()
        .mapLatest { ids ->
            val tracks = library.getTracks(ids)
            val played = library.playedAmong(ids)
            QueueTracks(tracks, tracks.filter { isKnown(it, played) }.mapTo(HashSet()) { it.id })
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), QueueTracks())

    /** null = todas; si no, las que pasan el filtro. */
    val visible: StateFlow<Set<TrackId>?> = combine(tracks, filter) { queue, filter ->
        when (filter) {
            QueueFilter.ALL -> null
            QueueFilter.KNOWN -> queue.known
            QueueFilter.DISCOVER -> queue.tracks.mapTo(HashSet()) { it.id } - queue.known
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun setFilter(value: QueueFilter) {
        _filter.value = value
        if (value == QueueFilter.DISCOVER) startDiscover()
    }

    private val _discover = MutableStateFlow(DiscoverList())
    val discover: StateFlow<DiscoverList> = _discover.asStateFlow()
    private var discoverKey: List<TrackId>? = null
    private var discoverPage = 0
    private var discoverJob: Job? = null

    /** Al abrir la pestaña: si la cola cambió desde la última vez, se empieza de nuevo con su género. */
    private fun startDiscover() {
        val key = tracks.value.tracks.map { it.id }
        if (key == discoverKey && (_discover.value.tracks.isNotEmpty() || _discover.value.loading)) return
        discoverJob?.cancel()
        discoverKey = key
        discoverPage = 0
        _discover.value = DiscoverList()
        loadMoreDiscover()
    }

    /** La siguiente página (al llegar al final de la lista). Salta páginas que solo traen repetidas. */
    fun loadMoreDiscover() {
        val current = _discover.value
        if (current.loading || current.end) return
        _discover.update { it.copy(loading = true) }
        discoverJob = viewModelScope.launch {
            val seeds = tracks.value.tracks
            val shown = current.tracks.mapTo(HashSet()) { identity(it) } + seeds.map { identity(it) }
            var fresh = emptyList<Track>()
            var attempts = 0
            var exhausted = false
            while (fresh.isEmpty() && attempts < MAX_EMPTY_PAGES) {
                val page = discovery.page(seeds, discoverPage++)
                if (page.isEmpty()) {
                    exhausted = true
                    break
                }
                fresh = page.filter { it.isRemote && identity(it) !in shown }.distinctBy(::identity)
                attempts++
            }
            _discover.update { it.copy(tracks = it.tracks + fresh, loading = false, end = exhausted || fresh.isEmpty()) }
        }
    }

    /** Suena ya, justo después de la actual: la cola (la lista) sigue igual después. */
    fun playDiscovered(track: Track) {
        _discover.update { list -> list.copy(tracks = list.tracks.filterNot { it.id == track.id }) }
        viewModelScope.launch {
            controller.playNext(listOf(track))
            val next = withTimeoutOrNull(PLAY_WAIT_MS) {
                controller.state.first { it.queue.getOrNull(it.currentIndex + 1)?.trackId == track.id }
            } ?: return@launch
            controller.playQueueItem(next.currentIndex + 1)
        }
    }

    internal companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val MAX_EMPTY_PAGES = 3
        private const val PLAY_WAIT_MS = 3_000L

        /** La misma canción subida dos veces cuenta una vez. */
        fun identity(track: Track): String = "${track.title.trim().lowercase()}|${track.artist.trim().lowercase()}"

        fun isKnown(track: Track, played: Set<TrackId>): Boolean = !track.isRemote || track.downloaded || track.liked || track.id in played
    }
}
