package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.QualityOptionsFinder
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** [options] es null mientras busca. */
data class QualityOptionsUiState(
    val title: String,
    val artist: String,
    val options: List<QualityOption>? = null,
    val offline: Boolean = false,
)

@HiltViewModel
class QualityOptionsViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val finder: QualityOptionsFinder,
    private val network: NetworkStatus,
) : ViewModel() {

    private val title: String = savedState[ARG_TITLE] ?: ""
    private val artist: String = savedState[ARG_ARTIST] ?: ""
    private val durationMs: Long = savedState[ARG_DURATION] ?: 0L

    private val _state = MutableStateFlow(QualityOptionsUiState(title, artist))
    val state: StateFlow<QualityOptionsUiState> = _state.asStateFlow()

    init {
        search()
    }

    fun search() {
        _state.value = QualityOptionsUiState(title, artist, offline = !network.canStream.value)
        viewModelScope.launch {
            val found = try {
                finder.find(title, artist, durationMs)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                emptyList()
            }
            _state.value = _state.value.copy(options = found)
        }
    }

    internal companion object {
        const val ARG_TITLE = "title"
        const val ARG_ARTIST = "artist"
        const val ARG_DURATION = "duration"
    }
}
