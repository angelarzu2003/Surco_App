package dev.angel.sonora.feature.video

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.DownloadedVideo
import dev.angel.sonora.core.domain.repository.DownloadedVideos
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** "Videos descargados"; null mientras se leen. */
@HiltViewModel
class DownloadedVideosViewModel @Inject constructor(private val downloaded: DownloadedVideos) : ViewModel(screenScope()) {

    val videos: StateFlow<List<DownloadedVideo>?> = downloaded.observe()
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun delete(video: DownloadedVideo) {
        viewModelScope.launch { downloaded.delete(video) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
