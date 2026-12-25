package dev.angel.sonora.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.TrackEditor
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class EditTrackViewModel @Inject constructor(private val editor: TrackEditor) : ViewModel(screenScope()) {
    fun save(track: Track, title: String, artist: String, album: String, onSaved: () -> Unit) {
        viewModelScope.launch {
            editor.rename(track, title, artist, album)
            onSaved()
        }
    }
}
