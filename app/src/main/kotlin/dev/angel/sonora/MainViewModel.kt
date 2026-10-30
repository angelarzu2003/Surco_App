package dev.angel.sonora

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.recommendation.AnalysisScheduler
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import dev.angel.sonora.core.data.playlist.PlaylistSync
import dev.angel.sonora.core.domain.repository.UpdateNotice
import dev.angel.sonora.core.domain.repository.AppUpdate
import dev.angel.sonora.core.domain.repository.UpdateProgress

@OptIn(FlowPreview::class)
@HiltViewModel
class MainViewModel @Inject constructor(
    settingsRepository: SettingsRepository,
    private val scanner: LibraryScanner,
    remoteTracks: RemoteTrackRepository,
    streamingConfig: StreamingConfig,
    private val analysis: AnalysisScheduler,
    private val library: LibraryRepository,
    private val playlistSync: PlaylistSync,
    private val updates: UpdateNotice,
) : ViewModel() {

    /** Versión nueva publicada (se revisa al arrancar y una vez al día). */
    val update: StateFlow<AppUpdate?> = updates.available
    val updateProgress: StateFlow<UpdateProgress> = updates.progress

    fun installUpdate() = updates.install()

    init {
        // Limpieza barata en segundo plano: un DELETE con subconsultas sobre tablas indexadas.
        viewModelScope.launch {
            val before = System.currentTimeMillis() / MS_PER_SECOND - streamingConfig.orphanRetention.inWholeSeconds
            remoteTracks.pruneOrphans(before)
        }
    }

    private val _settingsLoaded = MutableStateFlow(false)

    /** true cuando ya se leyeron los ajustes cifrados: antes, el tema sería el de fábrica (un destello). */
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .onEach { _settingsLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private var libraryStarted = false

    private val _sharedText = MutableStateFlow<String?>(null)

    /** Texto que otra app compartió a Sonora (el enlace de una lista); null cuando ya se atendió. */
    val sharedText: StateFlow<String?> = _sharedText.asStateFlow()

    fun onShared(text: String) {
        _sharedText.value = text
    }

    fun onSharedHandled() {
        _sharedText.value = null
    }

    /** Primer escaneo y vigilancia de cambios; una sola vez aunque la actividad se recree. */
    fun onPermissionGranted() {
        if (libraryStarted) return
        libraryStarted = true
        scanner.startWatching()
        // Las listas importadas se mantienen al día una vez por semana.
        playlistSync.schedule()
        updates.check()
        viewModelScope.launch {
            scanner.scan()
            // Análisis de audio: periódico (cargando y en reposo) y una pasada ahora para lo que falte.
            analysis.schedulePeriodic()
            analysis.runNow()
        }
        // Canciones que llegan con la app abierta (copiadas, descargadas): se analizan sin esperar a la carga.
        viewModelScope.launch {
            library.observeTrackCount().drop(1).distinctUntilChanged().debounce(LIBRARY_SETTLE).collect { analysis.runNow() }
        }
    }

    private companion object {
        const val MS_PER_SECOND = 1000L

        /** Espera a que termine de llegar una tanda de canciones antes de analizar. */
        val LIBRARY_SETTLE = 5.seconds
    }
}
