package dev.angel.sonora.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.repository.LibraryRepository
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

enum class QueueFilter { ALL, KNOWN, DISCOVER }

/** Las canciones de la cola con sus datos: cuáles ya conoces y cuáles faltan por descargar. */
data class QueueTracks(val tracks: List<Track> = emptyList(), val known: Set<TrackId> = emptySet()) {
    /** Las de internet sin descargar: "Descargar" las baja y "Guardar" las guarda sin bajarlas. */
    val notDownloaded: List<Track> get() = tracks.filter { it.isRemote && !it.downloaded }
}

/**
 * La lista dentro del reproductor (ADR 0032). "Música conocida" es lo que ya escuchaste o tienes (del teléfono,
 * descargado o con Me gusta); "Por descubrir", lo que nunca sonó.
 */
@HiltViewModel
class QueueViewModel @Inject constructor(controller: PlaybackController, private val library: LibraryRepository) : ViewModel() {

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
    }

    internal companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun isKnown(track: Track, played: Set<TrackId>): Boolean = !track.isRemote || track.downloaded || track.liked || track.id in played
    }
}
