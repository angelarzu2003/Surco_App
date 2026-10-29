package dev.angel.sonora.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.streaming.DownloadSpace
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** [items] es null mientras carga. Las terminadas se pueden reproducir en orden. */
data class DownloadsUiState(val items: List<Download>? = null, val storage: DownloadStorage? = null) {
    val playable: List<Download> get() = items.orEmpty().filter { it.state == DownloadState.DONE }
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(store: DownloadStore, space: DownloadSpace) : ViewModel() {
    val state: StateFlow<DownloadsUiState> = combine(store.observeAll(), space.observe()) { items, storage ->
        DownloadsUiState(items, storage)
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DownloadsUiState())

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
