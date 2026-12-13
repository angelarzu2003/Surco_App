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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** [options] es null mientras busca. */
data class QualityOptionsUiState(
    val title: String,
    val artist: String,
    val options: List<QualityOption>? = null,
    val flacOptions: List<QualityOption> = emptyList(),
    val offline: Boolean = false,
    /** Ya hay opciones, pero otras fuentes todavía no responden. */
    val searching: Boolean = false,
    val flacSearchStatus: FlacSearchStatus = FlacSearchStatus.NOT_SEARCHED,
)

enum class FlacSearchStatus {
    NOT_SEARCHED,
    SEARCHING,
    NOT_FOUND,
    FOUND,
    FAILED,
}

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

    private var searchJob: Job? = null

    /** Cada fuente aparece en cuanto responde; la lista vacía ("no hay opciones") solo cuando ya respondieron todas. */
    fun search() {
        searchJob?.cancel()
        _state.value = QualityOptionsUiState(title, artist, offline = !network.canStream.value, searching = true)
        searchJob = viewModelScope.launch {
            try {
                finder.findProgressive(title, artist, durationMs).collect { found ->
                    if (found.isNotEmpty()) _state.value = _state.value.copy(options = found)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                // Lo que ya se mostró se queda; si no había nada, "no hay opciones".
            }
            _state.value = _state.value.copy(options = _state.value.options.orEmpty(), searching = false)
        }
    }

    fun searchFlac() {
        val current = _state.value
        if (current.options == null || current.offline) return
        if (current.flacSearchStatus == FlacSearchStatus.SEARCHING || current.flacSearchStatus == FlacSearchStatus.FOUND) return
        _state.value = current.copy(flacSearchStatus = FlacSearchStatus.SEARCHING)
        viewModelScope.launch {
            val found = try {
                finder.findFlac(title, artist, durationMs)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                _state.value = _state.value.copy(flacSearchStatus = FlacSearchStatus.FAILED)
                return@launch
            }
            val latest = _state.value
            _state.value = latest.copy(
                flacOptions = found,
                flacSearchStatus = if (found.isEmpty()) FlacSearchStatus.NOT_FOUND else FlacSearchStatus.FOUND,
            )
        }
    }

    internal companion object {
        const val ARG_TITLE = "title"
        const val ARG_ARTIST = "artist"
        const val ARG_DURATION = "duration"
    }
}
