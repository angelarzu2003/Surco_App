package dev.angel.sonora.feature.playlists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.AddToPlaylistResult
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class SaveToPlaylistViewModel @Inject constructor(private val repository: PlaylistRepository) : ViewModel() {

    val playlists: StateFlow<List<Playlist>?> = repository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    suspend fun add(id: PlaylistId, trackIds: List<TrackId>, allowDuplicates: Boolean): AddToPlaylistResult =
        repository.addTracks(id, trackIds, allowDuplicates)

    suspend fun create(name: String, description: String): PlaylistId = repository.create(name, description)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
