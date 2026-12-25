package dev.angel.sonora.feature.settings

import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.FolderSelection
import dev.angel.sonora.core.domain.model.PerformanceMode
import dev.angel.sonora.core.domain.model.RefreshRates
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.domain.recommendation.RecommendationAlgorithm
import dev.angel.sonora.core.domain.repository.ArtworkFixState
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.MinimalSlider
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.performance.isLowEndDevice
import dev.angel.sonora.core.ui.theme.PastelPresets
import dev.angel.sonora.core.ui.tour.ScrollToTourSpot
import dev.angel.sonora.core.ui.tour.TourSpot
import dev.angel.sonora.core.ui.tour.tourSpot
import dev.angel.sonora.feature.settings.R as SettingsR
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpenServiceStatus: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenHeadphones: () -> Unit,
    onOpenYourData: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenFolders: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenReport: () -> Unit,
    onOpenIa: () -> Unit,
    onOpenWhatsNew: () -> Unit,
    onOpenChanges: (() -> Unit)?,
    viewModel: SettingsViewModel = hiltViewModel(),
    iaViewModel: IaAlgorithmViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(SettingsR.string.settings_title)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        val list = rememberLazyListState()
        ScrollToTourSpot(list, SETTINGS_TOUR_KEYS)
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            state = list,
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item(key = "update") { PendingUpdate(viewModel, iaViewModel, onOpenIa) }

            item { SectionHeader(stringResource(SettingsR.string.settings_appearance)) }
            item(key = "appearance") { AppearanceSettings(state.settings, viewModel) }
            item(key = "performance") { PerformanceSetting(state.settings.performanceMode, viewModel::setPerformanceMode) }
            item(key = "refresh_rate") { RefreshRateSetting(state.settings.refreshRateHz, viewModel::setRefreshRate) }

            item { SectionHeader(stringResource(SettingsR.string.settings_playback)) }
            item(key = "crossfade") { PlaybackSettings(state.settings, viewModel) }

            item { SectionHeader(stringResource(SettingsR.string.settings_audio_quality)) }
            item(key = "audio_quality") {
                GlassCard {
                    AudioQualitySettings(
                        settings = state.settings.streaming,
                        onUpdate = viewModel::updateStreaming,
                        audio = state.settings.audio,
                        onUpdateAudio = viewModel::updateAudio,
                        onOpenEqualizer = onOpenEqualizer,
                        onOpenHeadphones = onOpenHeadphones,
                    )
                }
            }

            item { SectionHeader(stringResource(R.string.nav_downloads)) }
            item(key = "downloads") {
                GlassCard { DownloadSettings(state.settings.streaming, viewModel::updateStreaming) }
            }

            item { SectionHeader(stringResource(SettingsR.string.ia_title)) }
            item(key = IA_KEY) { IaSettings(iaViewModel, onOpenIa) }

            item { SectionHeader(stringResource(SettingsR.string.settings_data_section)) }
            item(key = "your_data") { DataSettings(onOpenYourData) }

            item { SectionHeader(stringResource(SettingsR.string.settings_library)) }
            item(key = LIBRARY_KEY) {
                GlassCard { LibrarySettings(state, viewModel, onOpenFolders) }
            }

            item { SectionHeader(stringResource(SettingsR.string.settings_lyrics)) }
            item(key = "lyrics") {
                GlassCard { LyricsSettings(state.settings.lyricsSources, viewModel::setLyricsSources) }
            }

            item { SectionHeader(stringResource(SettingsR.string.settings_videos)) }
            item(key = VIDEOS_KEY) { VideoSettings(state.settings, viewModel) }

            item { SectionHeader(stringResource(SettingsR.string.settings_about)) }
            item(key = "about") {
                AboutSettings(version, onOpenChanges, onOpenWhatsNew, onOpenLicenses, onOpenPrivacy, onOpenServiceStatus, onOpenReport)
            }
        }
    }
}

@Composable
private fun PendingUpdate(viewModel: SettingsViewModel, iaViewModel: IaAlgorithmViewModel, onOpenIa: () -> Unit) {
    val update by viewModel.update.collectAsStateWithLifecycle()
    val progress by viewModel.updateProgress.collectAsStateWithLifecycle()
    val ia by iaViewModel.state.collectAsStateWithLifecycle()
    PendingUpdateCard(update, progress, ia.updates, onInstall = viewModel::installUpdate, onOpenIa = onOpenIa)
}

@Composable
private fun AppearanceSettings(settings: AppSettings, viewModel: SettingsViewModel) {
    GlassCard {
        Text(
            text = stringResource(SettingsR.string.settings_theme),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
        )
        THEME_ORDER.forEach { mode ->
            val selected = settings.themeMode == mode
            ListItem(
                headlineContent = { Text(stringResource(mode.label)) },
                supportingContent = mode.description?.let { { Text(stringResource(it)) } },
                leadingContent = { RadioButton(selected = selected, onClick = null) },
                trailingContent = { ThemeSwatches(mode) },
                colors = TransparentItem,
                modifier = Modifier.selectable(
                    selected = selected,
                    role = Role.RadioButton,
                    onClick = { viewModel.setThemeMode(mode) },
                ),
            )
        }
        if (settings.themeMode == ThemeMode.PINK) {
            PalettePicker(
                selected = settings.pastelPalette,
                customColor = settings.customColor,
                onSelect = { viewModel.setPastelPalette(it) },
                onCustom = { viewModel.setPastelPalette(PastelPresets.CUSTOM, it) },
            )
        }
        // El tema Rosa tiene su propia paleta: los colores del fondo de pantalla no aplican.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && settings.themeMode != ThemeMode.PINK) {
            SwitchRow(
                title = stringResource(SettingsR.string.settings_dynamic_color),
                description = stringResource(SettingsR.string.settings_dynamic_color_desc),
                checked = settings.dynamicColor,
                onChange = viewModel::setDynamicColor,
            )
        }
        SeasonalSnowSetting()
    }
}

@Composable
private fun PlaybackSettings(settings: AppSettings, viewModel: SettingsViewModel) {
    GlassCard {
        CrossfadeSetting(settings.crossfadeSeconds, viewModel::setCrossfadeSeconds)
        SwitchRow(
            title = stringResource(SettingsR.string.settings_automix),
            description = stringResource(SettingsR.string.settings_automix_desc),
            checked = settings.automix,
            onChange = viewModel::setAutomix,
        )
        // Con el ahorro de batería el audio va comprimido al chip: no hay silencio que reconocer.
        val silence = if (settings.audio.offloadActive) {
            SettingsR.string.settings_skip_silence_offload
        } else {
            SettingsR.string.settings_skip_silence_desc
        }
        SwitchRow(
            title = stringResource(SettingsR.string.settings_skip_silence),
            description = stringResource(silence),
            checked = settings.skipSilence,
            onChange = viewModel::setSkipSilence,
        )
    }
}

@Composable
private fun IaSettings(viewModel: IaAlgorithmViewModel, onOpen: () -> Unit) {
    val ia by viewModel.state.collectAsStateWithLifecycle()
    val algorithm = when (ia.algorithm) {
        RecommendationAlgorithm.CURRENT -> SettingsR.string.ia_current
        RecommendationAlgorithm.IA_LIGHT -> SettingsR.string.ia_light
        RecommendationAlgorithm.IA_FULL -> SettingsR.string.ia_full
    }
    GlassCard {
        LinkRow(
            title = stringResource(SettingsR.string.ia_title),
            description = stringResource(algorithm),
            icon = Icons.Rounded.AutoAwesome,
            arrow = false,
            onClick = onOpen,
            modifier = Modifier.tourSpot(TourSpot.RECOMMENDATIONS),
        )
    }
}

@Composable
private fun DataSettings(onOpenYourData: () -> Unit) {
    GlassCard {
        LinkRow(
            title = stringResource(SettingsR.string.settings_your_data),
            description = stringResource(SettingsR.string.settings_your_data_summary),
            icon = Icons.Rounded.Insights,
            arrow = false,
            onClick = onOpenYourData,
        )
        LinkRow(
            title = stringResource(SettingsR.string.settings_backup),
            description = stringResource(SettingsR.string.settings_backup_summary),
            icon = Icons.Rounded.Backup,
            arrow = false,
            onClick = onOpenYourData,
        )
    }
}

@Composable
private fun VideoSettings(settings: AppSettings, viewModel: SettingsViewModel) {
    GlassCard {
        SwitchRow(
            title = stringResource(SettingsR.string.settings_hidden_videos),
            description = stringResource(SettingsR.string.settings_hidden_videos_desc),
            checked = settings.hiddenVideos,
            modifier = Modifier.tourSpot(TourSpot.VIDEOS),
            icon = Icons.Rounded.OndemandVideo,
            onChange = viewModel::setHiddenVideos,
        )
        if (settings.hiddenVideos) {
            SwitchRow(
                title = stringResource(SettingsR.string.settings_skip_sponsors),
                description = stringResource(SettingsR.string.settings_skip_sponsors_desc),
                checked = settings.skipSponsors,
                icon = Icons.Rounded.FastForward,
                onChange = viewModel::setSkipSponsors,
            )
        }
    }
}

@Composable
private fun AboutSettings(
    version: String,
    onOpenChanges: (() -> Unit)?,
    onOpenWhatsNew: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenServiceStatus: () -> Unit,
    onOpenReport: () -> Unit,
) {
    GlassCard {
        val name = stringResource(SettingsR.string.settings_version, version)
        if (onOpenChanges != null) {
            LinkRow(name, stringResource(SettingsR.string.settings_version_changes), onOpenChanges, icon = Icons.Rounded.GridView)
        } else {
            ListItem(headlineContent = { Text(name) }, colors = TransparentItem)
        }
        LinkRow(
            title = stringResource(SettingsR.string.settings_whats_new),
            description = stringResource(SettingsR.string.settings_whats_new_desc),
            icon = Icons.Rounded.AutoAwesome,
            onClick = onOpenWhatsNew,
        )
        LinkRow(
            title = stringResource(SettingsR.string.settings_licenses),
            description = stringResource(SettingsR.string.settings_licenses_desc),
            icon = Icons.Rounded.Description,
            onClick = onOpenLicenses,
        )
        // Al final de Ajustes, como en las apps de siempre.
        LinkRow(
            title = stringResource(SettingsR.string.privacy_title),
            description = stringResource(SettingsR.string.privacy_entry_desc),
            icon = Icons.Rounded.PrivacyTip,
            onClick = onOpenPrivacy,
        )
        // Si una canción en línea no carga: ¿es el servicio? (solo "En línea" / "Con problemas").
        LinkRow(
            title = stringResource(SettingsR.string.service_status_title),
            description = stringResource(SettingsR.string.service_status_entry_desc),
            icon = Icons.Rounded.CloudQueue,
            onClick = onOpenServiceStatus,
        )
        // Discreto, al final: para cuando algo no funciona (ver feature:report).
        LinkRow(
            title = stringResource(SettingsR.string.settings_report),
            description = stringResource(SettingsR.string.settings_report_desc),
            icon = Icons.Rounded.Feedback,
            onClick = onOpenReport,
        )
    }
}

@Composable
private fun LibrarySettings(state: SettingsUiState, viewModel: SettingsViewModel, onOpenFolders: () -> Unit) {
    val scanning = state.scanState is ScanState.Scanning
    ListItem(
        headlineContent = { Text(stringResource(R.string.action_rescan)) },
        supportingContent = {
            Text(
                when (state.scanState) {
                    ScanState.Scanning -> stringResource(SettingsR.string.settings_scanning)
                    is ScanState.Failed -> stringResource(SettingsR.string.settings_scan_failed)
                    else -> songCount(state.trackCount)
                },
            )
        },
        trailingContent = {
            if (scanning) {
                CircularProgressIndicator(Modifier.size(24.dp))
            } else {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
            }
        },
        colors = TransparentItem,
        modifier = Modifier.clickable(enabled = !scanning, onClick = viewModel::rescan),
    )
    FindArtworkRow(viewModel)
    var duplicates by rememberSaveable { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(stringResource(SettingsR.string.duplicates_title)) },
        supportingContent = { Text(stringResource(SettingsR.string.duplicates_desc)) },
        trailingContent = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
        colors = TransparentItem,
        modifier = Modifier.clickable { duplicates = true },
    )
    if (duplicates) DuplicatesSheet(onDismiss = { duplicates = false })
    var names by rememberSaveable { mutableStateOf(false) }
    LinkRow(
        title = stringResource(SettingsR.string.names_title),
        description = stringResource(SettingsR.string.names_summary),
        icon = Icons.Rounded.AutoFixHigh,
        arrow = false,
        onClick = { names = true },
        modifier = Modifier.tourSpot(TourSpot.CLEAN_NAMES),
    )
    if (names) NameCleanupSheet(onDismiss = { names = false })
    var restoreNames by rememberSaveable { mutableStateOf(false) }
    LinkRow(
        title = stringResource(SettingsR.string.restore_names_title),
        description = stringResource(SettingsR.string.restore_names_summary),
        icon = Icons.Rounded.Refresh,
        arrow = false,
        onClick = { restoreNames = true },
        modifier = Modifier.tourSpot(TourSpot.RESTORE_NAMES),
    )
    if (restoreNames) NameRestoreSheet(onDismiss = { restoreNames = false })
    SwitchRow(
        title = stringResource(SettingsR.string.settings_reorder_locked),
        description = stringResource(SettingsR.string.settings_reorder_locked_desc),
        checked = state.settings.reorderLocked,
        onChange = viewModel::setReorderLocked,
    )
    // Una sola entrada: antes había "Carpetas de música" (el selector de Android) y "Carpetas escaneadas" (el
    // explorador) y no se entendía cuál usar. El explorador ya trae el permiso, la tarjeta SD y el selector de Android.
    val phoneAccess by viewModel.phoneAccess.collectAsStateWithLifecycle()
    val included = state.folders.filter { FolderSelection.isIncluded(it.path, state.settings.excludedFolders) }
    ListItem(
        headlineContent = { Text(stringResource(R.string.folders_manage_title)) },
        supportingContent = {
            Text(
                when {
                    !phoneAccess && state.folders.isEmpty() -> stringResource(R.string.folders_summary_none)

                    state.folders.isEmpty() -> stringResource(SettingsR.string.settings_folders_empty)

                    else -> stringResource(
                        SettingsR.string.folders_in_library,
                        songCount(included.sumOf { it.trackCount }),
                        pluralStringResource(R.plurals.count_music_folders, included.size, included.size),
                    )
                },
            )
        },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
        colors = TransparentItem,
        modifier = Modifier.clickable(onClick = onOpenFolders),
    )
}

/** "Buscar carátulas de todas las canciones": muestra el avance y, al terminar, cuántas se encontraron. */
@Composable
private fun FindArtworkRow(viewModel: SettingsViewModel) {
    val artwork by viewModel.artworkState.collectAsStateWithLifecycle()
    val running = artwork is ArtworkFixState.Running
    ListItem(
        headlineContent = { Text(stringResource(SettingsR.string.settings_find_artwork)) },
        supportingContent = {
            Text(
                when (val state = artwork) {
                    is ArtworkFixState.Running -> if (state.total == 0) {
                        stringResource(SettingsR.string.settings_find_artwork_starting)
                    } else {
                        val position = minOf(state.done + 1, state.total)
                        stringResource(SettingsR.string.settings_find_artwork_running, position, state.total, state.current)
                    }

                    is ArtworkFixState.Done -> if (state.pending > 0) {
                        stringResource(
                            SettingsR.string.settings_find_artwork_done_pending,
                            state.found,
                            state.own,
                            state.defaulted,
                            state.pending,
                        )
                    } else {
                        stringResource(SettingsR.string.settings_find_artwork_done, state.found, state.own, state.defaulted)
                    }

                    is ArtworkFixState.Paused -> stringResource(SettingsR.string.settings_find_artwork_paused, state.done, state.total)

                    ArtworkFixState.Offline -> stringResource(R.string.settings_find_artwork_offline)

                    ArtworkFixState.Idle -> stringResource(SettingsR.string.settings_find_artwork_desc)
                },
            )
        },
        trailingContent = {
            if (running) {
                CircularProgressIndicator(Modifier.size(24.dp))
            } else {
                Icon(Icons.Rounded.ImageSearch, contentDescription = null)
            }
        },
        colors = TransparentItem,
        modifier = Modifier.clickable(enabled = !running, onClick = viewModel::findArtwork),
    )
}

/** Las filas no llevan fondo propio: el vidrio de la tarjeta se ve a través. */
internal val TransparentItem: ListItemColors
    @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

/** Modo Eco: lo que cuesta el vidrio se nota en teléfonos modestos; se puede forzar en cualquier sentido. */
@Composable
private fun PerformanceSetting(selected: PerformanceMode, onSelect: (PerformanceMode) -> Unit) {
    val context = LocalContext.current
    val lowEnd = remember { isLowEndDevice(context) }
    GlassCard(Modifier.padding(top = 12.dp)) {
        Text(
            text = stringResource(SettingsR.string.settings_performance),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
        )
        PerformanceMode.entries.forEach { mode ->
            val (title, description) = when (mode) {
                PerformanceMode.AUTO ->
                    SettingsR.string.settings_performance_auto to
                        if (lowEnd) SettingsR.string.settings_performance_auto_on else SettingsR.string.settings_performance_auto_off

                PerformanceMode.ECO -> SettingsR.string.settings_performance_eco to SettingsR.string.settings_performance_eco_desc

                PerformanceMode.FULL -> SettingsR.string.settings_performance_full to SettingsR.string.settings_performance_full_desc
            }
            ListItem(
                headlineContent = { Text(stringResource(title)) },
                supportingContent = { Text(stringResource(description)) },
                leadingContent = { RadioButton(selected = selected == mode, onClick = null) },
                colors = TransparentItem,
                modifier = Modifier.selectable(selected = selected == mode, role = Role.RadioButton, onClick = { onSelect(mode) }),
            )
        }
    }
}

/**
 * Frecuencia de la pantalla para la app: solo las que tiene esta pantalla (con su resolución actual, como las aplica
 * `applyRefreshRate`). Con una sola no hay nada que elegir y no se muestra.
 */
@Composable
private fun RefreshRateSetting(selected: Int, onSelect: (Int) -> Unit) {
    val view = LocalView.current
    val offered = remember(view) {
        val display = view.display ?: return@remember emptyList()
        val current = display.mode
        RefreshRates.offered(
            display.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                .map { it.refreshRate },
        )
    }
    if (offered.size < 2) return
    val shown = RefreshRates.shown(selected, offered)
    GlassCard(Modifier.padding(top = 12.dp)) {
        Text(
            text = stringResource(R.string.settings_refresh_rate),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
        )
        offered.forEach { hz ->
            val description = when (hz) {
                offered.last() -> stringResource(R.string.settings_refresh_rate_smoothest)
                offered.first() -> stringResource(R.string.settings_refresh_rate_saver)
                else -> null
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_refresh_rate_hz, hz)) },
                supportingContent = description?.let { { Text(it) } },
                leadingContent = { RadioButton(selected = shown == hz, onClick = null) },
                colors = TransparentItem,
                modifier = Modifier.selectable(selected = shown == hz, role = Role.RadioButton, onClick = { onSelect(hz) }),
            )
        }
    }
}

/** El valor se guarda al soltar el control, no en cada paso del arrastre. */
@Composable
private fun CrossfadeSetting(seconds: Int, onChange: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging?.roundToInt() ?: seconds
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(SettingsR.string.settings_crossfade), style = MaterialTheme.typography.bodyLarge)
        Text(
            text = if (shown == 0) {
                stringResource(SettingsR.string.settings_crossfade_off)
            } else {
                stringResource(SettingsR.string.settings_crossfade_seconds, shown)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MinimalSlider(
            value = dragging ?: seconds.toFloat(),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onChange(it.roundToInt()) }
                dragging = null
            },
            valueRange = 0f..AppSettings.MAX_CROSSFADE_SECONDS.toFloat(),
            steps = AppSettings.MAX_CROSSFADE_SECONDS - 1,
        )
    }
}

private val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.DARK -> SettingsR.string.theme_dark
        ThemeMode.LIGHT -> SettingsR.string.theme_light
        ThemeMode.PINK -> SettingsR.string.theme_pink
        ThemeMode.SYSTEM -> SettingsR.string.theme_system
    }

/** Donde está "Lo nuevo en Surco", para el paseo guiado. */
private const val IA_KEY = "ia"
private const val LIBRARY_KEY = "library"
private const val VIDEOS_KEY = "videos"
private val SETTINGS_TOUR_KEYS = mapOf(
    TourSpot.RECOMMENDATIONS to IA_KEY,
    TourSpot.CLEAN_NAMES to LIBRARY_KEY,
    TourSpot.RESTORE_NAMES to LIBRARY_KEY,
    TourSpot.VIDEOS to VIDEOS_KEY,
)
