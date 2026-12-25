package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.AudioEffectsSettings
import dev.angel.sonora.core.domain.model.FolderSelection
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.MusicFolder
import dev.angel.sonora.core.domain.model.PerformanceMode
import dev.angel.sonora.core.domain.model.ScanProgress
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.domain.repository.AppUpdate
import dev.angel.sonora.core.domain.repository.ArtworkFixState
import dev.angel.sonora.core.domain.repository.ArtworkFixer
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.LyricsCache
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.UpdateNotice
import dev.angel.sonora.core.domain.repository.UpdateProgress
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val scanState: ScanState = ScanState.Idle,
    val trackCount: Int = 0,
    val folders: List<FolderSummary> = emptyList(),
)

// Una función de una línea por cada ajuste de la pantalla: separarlas no aclararía nada.
@Suppress("TooManyFunctions")
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val scanner: LibraryScanner,
    library: LibraryRepository,
    private val artworkFixer: ArtworkFixer,
    private val updates: UpdateNotice,
    private val lyricsCache: LyricsCache,
) : ViewModel(screenScope()) {

    /** Versión nueva publicada: tarjeta arriba de Ajustes. */
    val update: StateFlow<AppUpdate?> = updates.available
    val updateProgress: StateFlow<UpdateProgress> = updates.progress

    fun installUpdate() = updates.install()

    /** Progreso de "Buscar carátulas de todas las canciones" (sigue aunque se cierre Ajustes). */
    val artworkState: StateFlow<ArtworkFixState> = artworkFixer.state

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settings,
        scanner.state,
        library.observeTrackCount(),
        scanner.availableFolders,
    ) { settings, scan, count, folders -> SettingsUiState(settings, scan, count, folders) }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsUiState())

    fun setPerformanceMode(mode: PerformanceMode) {
        viewModelScope.launch { settingsRepository.setPerformanceMode(mode) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    /** Una combinación del tema Rosa, o "Tu color" con el ARGB elegido en la rueda. */
    fun setPastelPalette(id: String, customColor: Int? = null) {
        viewModelScope.launch { settingsRepository.setPastelPalette(id, customColor) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch { settingsRepository.setCrossfadeSeconds(seconds) }
    }

    fun setReorderLocked(locked: Boolean) {
        viewModelScope.launch { settingsRepository.setReorderLocked(locked) }
    }

    fun setHiddenVideos(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setHiddenVideos(enabled) }
    }

    /** Si se suma una fuente, las canciones recordadas "sin letra" se le preguntan la próxima vez que suenen. */
    fun setLyricsSources(sources: List<LyricsSource>) {
        viewModelScope.launch {
            val before = settingsRepository.settings.first().lyricsSources
            settingsRepository.setLyricsSources(sources)
            if (sources.any { it !in before }) lyricsCache.forgetMissing()
        }
    }

    fun setSkipSponsors(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSkipSponsors(enabled) }
    }

    fun setAutomix(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutomix(enabled) }
    }

    fun setSkipSilence(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSkipSilence(enabled) }
    }

    /** Incluye o excluye una carpeta y vuelve a escanear para que la biblioteca refleje el cambio. */
    fun setFolderIncluded(path: String, included: Boolean) {
        viewModelScope.launch {
            settingsRepository.setFolderExcluded(path, excluded = !included)
            scanner.scan()
        }
    }

    /** Incluye o excluye muchas carpetas de una vez (buscador, grupos y "solo música") y escanea una sola vez. */
    fun setFoldersIncluded(paths: Collection<String>, included: Boolean) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val current = uiState.value
            val old = current.settings.excludedFolders
            val updated = FolderSelection.update(current.folders.map { it.path }, old, paths, include = included)
            settingsRepository.setFoldersExcluded(old - updated, excluded = false)
            settingsRepository.setFoldersExcluded(updated - old, excluded = true)
            scanner.scan()
        }
    }

    fun setRefreshRate(hz: Int) {
        viewModelScope.launch { settingsRepository.setRefreshRate(hz) }
    }

    fun updateStreaming(transform: (StreamingSettings) -> StreamingSettings) {
        viewModelScope.launch { settingsRepository.updateStreaming(transform) }
    }

    fun updateAudio(transform: (AudioEffectsSettings) -> AudioEffectsSettings) {
        viewModelScope.launch { settingsRepository.updateAudio(transform) }
    }

    fun findArtwork() = artworkFixer.start()

    val musicFolders: StateFlow<List<MusicFolder>> = scanner.musicFolders
    val phoneAccess: StateFlow<Boolean> = scanner.phoneAccess
    val scanProgress: StateFlow<ScanProgress?> = scanner.scanProgress

    fun addFolder(uri: String) {
        viewModelScope.launch { scanner.addFolder(uri) }
    }

    fun removeFolder(uri: String) {
        viewModelScope.launch { scanner.removeFolder(uri) }
    }

    fun replaceFolder(old: String, new: String) {
        viewModelScope.launch { scanner.replaceFolder(old, new) }
    }

    fun rescan() {
        viewModelScope.launch { scanner.scan() }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
