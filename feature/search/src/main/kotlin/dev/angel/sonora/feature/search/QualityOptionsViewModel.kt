package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.FlacWatch
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.QualityOptionsFinder
import dev.angel.sonora.core.domain.streaming.VersionDownload
import dev.angel.sonora.core.domain.streaming.WatchedSong
import dev.angel.sonora.core.domain.streaming.versionDownloads
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    /** La búsqueda en FLAC falló en una red Wi-Fi: hay proveedores de internet que bloquean esa página. */
    val flacFailedOnWifi: Boolean = false,
    /** Se pidió un aviso si la canción sale en FLAC. */
    val watchingFlac: Boolean = false,
) {
    /** Lo mejor que se puede bajar cuando no hay FLAC; un concierto no, que es otra grabación. */
    val bestOnline: QualityOption? get() = options?.firstOrNull { it.remote != null && it.remote?.live == false }
}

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
    private val watch: FlacWatch,
    downloads: DownloadStore,
    downloader: Downloader,
) : ViewModel(screenScope()) {

    private val title: String = savedState[ARG_TITLE] ?: ""
    private val artist: String = savedState[ARG_ARTIST] ?: ""
    private val durationMs: Long = savedState[ARG_DURATION] ?: 0L

    /** De dónde viene la canción; vacío si solo se sabe su nombre (el aviso de "ya está en FLAC"). */
    private val uri: String = savedState[ARG_URI] ?: ""

    private val _state = MutableStateFlow(QualityOptionsUiState(title, artist))
    val state: StateFlow<QualityOptionsUiState> = _state.asStateFlow()

    /** De las opciones en pantalla, las que ya están en el teléfono, las que bajan y las que no se lograron. */
    val versions: StateFlow<Map<QualityOption, VersionDownload>> =
        combine(_state, downloads.observeAll(), downloader.formatRequests) { state, all, requests ->
            versionDownloads(state.flacOptions + state.options.orEmpty(), all, requests)
        }.keepTrying(ErrorCode.SEARCH_QUALITY_OPTIONS).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    private val song = WatchedSong(title, artist, durationMs)

    init {
        search()
        viewModelScope.launch {
            val watching = watch.isWatching(song)
            _state.update { it.copy(watchingFlac = watching) }
        }
    }

    private var searchJob: Job? = null

    /** Cada fuente aparece en cuanto responde; la lista vacía ("no hay opciones") solo cuando ya respondieron todas. */
    fun search() {
        searchJob?.cancel()
        _state.update {
            QualityOptionsUiState(title, artist, offline = !network.canStream.value, searching = true, watchingFlac = it.watchingFlac)
        }
        searchJob = viewModelScope.launch {
            try {
                finder.findProgressive(title, artist, durationMs, uri).collect { found ->
                    if (found.isNotEmpty()) _state.update { it.copy(options = found) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // Lo que ya se mostró se queda; si no había nada, "no hay opciones".
                Faults.note(ErrorCode.SEARCH_QUALITY_OPTIONS, e)
            }
            _state.update { it.copy(options = it.options.orEmpty(), searching = false) }
        }
    }

    fun searchFlac() {
        val current = _state.value
        if (current.options == null || current.offline) return
        if (current.flacSearchStatus == FlacSearchStatus.SEARCHING || current.flacSearchStatus == FlacSearchStatus.FOUND) return
        _state.value = current.copy(flacSearchStatus = FlacSearchStatus.SEARCHING)
        viewModelScope.launch {
            var failed = false
            try {
                // El primero se muestra sin esperar a los demás.
                finder.findFlacProgressive(title, artist, durationMs).collect { found -> _state.update { it.copy(flacOptions = found) } }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                failed = true
            }
            _state.update {
                val status = when {
                    it.flacOptions.isNotEmpty() -> FlacSearchStatus.FOUND

                    failed -> FlacSearchStatus.FAILED

                    // Otra fuente ya lo dio en FLAC (Jamendo, Internet Archive): no se dice que no existe.
                    it.bestOnline?.candidate?.codec?.isLossless == true -> FlacSearchStatus.FOUND

                    else -> FlacSearchStatus.NOT_FOUND
                }
                it.copy(flacSearchStatus = status, flacFailedOnWifi = failed && !network.isMetered.value)
            }
            // Ya salió: no hace falta el aviso.
            if (_state.value.flacSearchStatus == FlacSearchStatus.FOUND && _state.value.watchingFlac) watchFlac(false)
        }
    }

    /** "Avisarme si sale en FLAC". */
    fun watchFlac(watching: Boolean) {
        _state.update { it.copy(watchingFlac = watching) }
        viewModelScope.launch { watch.setWatching(song, watching) }
    }

    internal companion object {
        const val ARG_TITLE = "title"
        const val ARG_ARTIST = "artist"
        const val ARG_DURATION = "duration"
        const val ARG_URI = "uri"
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
