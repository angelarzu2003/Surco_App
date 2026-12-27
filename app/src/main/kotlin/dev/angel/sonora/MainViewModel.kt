package dev.angel.sonora

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.playlist.PlaylistSync
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.recommendation.AnalysisScheduler
import dev.angel.sonora.core.domain.repository.AppUpdate
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.UpdateNotice
import dev.angel.sonora.core.domain.repository.UpdateProgress
import dev.angel.sonora.core.domain.streaming.QualityImprover
import dev.angel.sonora.core.ui.performance.isLowEndDevice
import dev.angel.sonora.engine.playback.SavedQueue
import dev.angel.sonora.engine.streaming.chain.StreamWarmup
import dev.angel.sonora.shortcuts.AppShortcut
import dev.angel.sonora.ui.InfiniteMix
import dev.angel.sonora.update.PostponedUpdate
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val scanner: LibraryScanner,
    remoteTracks: RemoteTrackRepository,
    streamingConfig: StreamingConfig,
    private val analysis: AnalysisScheduler,
    private val library: LibraryRepository,
    private val playlistSync: PlaylistSync,
    private val updates: UpdateNotice,
    infiniteMix: InfiniteMix,
    private val streamWarmup: StreamWarmup,
    private val qualityImprover: QualityImprover,
) : ViewModel(screenScope()) {

    /** Versión nueva publicada (se revisa al arrancar, al volver a la app y una vez al día). */
    val update: StateFlow<AppUpdate?> = updates.available

    private val foregroundTick = MutableStateFlow(0L)

    /**
     * Lo que se muestra en el cuadro: la versión nueva salvo que se haya dejado "para más tarde" con la app abierta
     * (una obligatoria sale siempre). Al cerrar y abrir la app vuelve a salir (ver [PostponedUpdate]).
     */
    val updatePrompt: StateFlow<AppUpdate?> = combine(updates.available, foregroundTick) { available, _ ->
        available?.takeIf { it.required || !PostponedUpdate.isPostponed(it.version) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun postponeUpdate(version: String) {
        PostponedUpdate.postpone(version)
        foregroundTick.value = System.currentTimeMillis()
    }

    /** El botón "Actualizar" de Inicio: vuelve a abrir el cuadro con las novedades. */
    fun showUpdate() {
        PostponedUpdate.clear()
        foregroundTick.value = System.currentTimeMillis()
    }
    val updateProgress: StateFlow<UpdateProgress> = updates.progress

    fun installUpdate() = updates.install()

    init {
        // Los mixes del recomendador se alargan solos mientras suenan (ver InfiniteMix).
        infiniteMix.start()
        // Limpieza barata en segundo plano: un DELETE con subconsultas sobre tablas indexadas. Respeta la cola guardada
        // (vuelve al abrir y la que suena se anota al terminar).
        viewModelScope.launch {
            val before = System.currentTimeMillis() / MS_PER_SECOND - streamingConfig.orphanRetention.inWholeSeconds
            remoteTracks.pruneOrphans(before, keep = SavedQueue.trackIds(context))
        }
    }

    private val _settingsLoaded = MutableStateFlow(false)

    /** true cuando ya se leyeron los ajustes cifrados: antes, el tema sería el de fábrica (un destello). */
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .onEach { _settingsLoaded.value = true }
        .keepTrying()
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

    private val _shortcut = MutableStateFlow<AppShortcut?>(null)

    /** El acceso del icono con el que se abrió la app; null cuando ya se atendió. */
    val shortcut: StateFlow<AppShortcut?> = _shortcut.asStateFlow()

    fun onShortcut(shortcut: AppShortcut) {
        _shortcut.value = shortcut
    }

    fun onShortcutHandled() {
        _shortcut.value = null
    }

    private var lastScanMs = 0L

    /** Al volver a la app: lo nuevo en las carpetas elegidas; un escaneo sin cambios casi no cuesta. */
    fun onForeground() {
        // El reproductor de YouTube se baja con la app abierta y no al tocar la primera canción. Una sola vez por
        // proceso (start() lo cuida): volver al frente no repite el trabajo.
        streamWarmup.start()
        // Si el teléfono cortó "Mejorar calidad" al salir de la app, sigue sola. Un momento después: Android solo la deja
        // seguir con el teléfono dormido si la pide una app que ya está a la vista.
        viewModelScope.launch {
            delay(ON_SCREEN)
            qualityImprover.resume()
        }
        val now = System.currentTimeMillis()
        foregroundTick.value = now
        // Aunque la app estuviera en segundo plano: ¿hay versión nueva? (con su propio límite de frecuencia).
        if (libraryStarted) updates.check()
        if (!libraryStarted || now - lastScanMs < FOREGROUND_RESCAN_MS) return
        lastScanMs = now
        viewModelScope.launch { scanner.scan() }
    }

    /** Primer escaneo y vigilancia de cambios; una sola vez aunque la actividad se recree. */
    fun start() {
        if (libraryStarted) return
        libraryStarted = true
        lastScanMs = System.currentTimeMillis()
        scanner.startWatching()
        // Las listas importadas se mantienen al día una vez por semana.
        playlistSync.schedule()
        updates.check()
        viewModelScope.launch {
            scanner.scan()
            // Análisis de audio: periódico (cargando y en reposo) y una pasada ahora para lo que falte.
            analysis.schedulePeriodic()
            analyzeUnlessEco()
        }
        // Canciones que llegan con la app abierta (copiadas, descargadas): se analizan sin esperar a la carga.
        viewModelScope.launch {
            library.observeTrackCount().drop(1).distinctUntilChanged().debounce(LIBRARY_SETTLE).keepTrying().collect { analyzeUnlessEco() }
        }
    }

    /** En Modo Eco el análisis no compite con la app abierta: espera al trabajo periódico (cargando y en reposo). */
    private suspend fun analyzeUnlessEco() {
        if (!settingsRepository.settings.first().performanceMode.ecoActive(isLowEndDevice(context))) analysis.runNow()
    }

    private companion object {
        const val MS_PER_SECOND = 1000L
        const val FOREGROUND_RESCAN_MS = 5L * 60 * 1000

        /** Espera a que termine de llegar una tanda de canciones antes de analizar. */
        val LIBRARY_SETTLE = 5.seconds

        /** Lo que se espera para dar por hecho que la app ya se ve. */
        val ON_SCREEN = 1.seconds
    }
}
