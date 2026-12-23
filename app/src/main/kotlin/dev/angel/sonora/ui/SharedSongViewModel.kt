package dev.angel.sonora.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.SharedMusic
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.repository.SongFinder
import dev.angel.sonora.core.domain.repository.resolve
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Una canción que compartieron a Surco (desde otro Surco o desde YouTube Music): se busca y se pone a sonar. */
@HiltViewModel
class SharedSongViewModel @Inject constructor(private val finder: SongFinder, private val remoteTracks: RemoteTrackRepository) :
    ViewModel() {

    /** [onReady] con la canción lista para sonar, o [onMissing] si no apareció (borrada, sin red). */
    fun open(song: SharedMusic.Song, onReady: (Track) -> Unit, onMissing: () -> Unit) {
        viewModelScope.launch {
            val found = try {
                finder.resolve(song)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.PLAYLIST_SHARED_SONG, e)
                null
            }
            val track = found?.let { remoteTracks.upsert(listOf(it)).firstOrNull() }
            if (track != null) onReady(track) else onMissing()
        }
    }
}
