package dev.angel.sonora.feature.playlists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AddToPlaylistResult
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

@HiltViewModel
class SaveToPlaylistViewModel @Inject constructor(private val repository: PlaylistRepository) : ViewModel(screenScope()) {

    val playlists: StateFlow<List<Playlist>?> = repository.observePlaylists()
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    suspend fun add(id: PlaylistId, trackIds: List<TrackId>, allowDuplicates: Boolean): AddToPlaylistResult =
        repository.addTracks(id, trackIds, allowDuplicates)

    /** Crea la lista ya con sus canciones. Termina aunque se cierre la hoja: a medias quedaba una lista vacía. */
    suspend fun create(name: String, description: String, trackIds: List<TrackId>) {
        withContext(NonCancellable) {
            val id = repository.create(name, description)
            repository.addTracks(id, trackIds, allowDuplicates = true)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
