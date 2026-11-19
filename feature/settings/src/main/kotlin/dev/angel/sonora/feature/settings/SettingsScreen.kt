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
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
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
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.domain.repository.ArtworkFixState
import dev.angel.sonora.core.domain.repository.UpdateProgress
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
import dev.angel.sonora.feature.settings.R as SettingsR
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenYourData: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenFolders: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenReport: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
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
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item(key = "update") {
                val update by viewModel.update.collectAsStateWithLifecycle()
                val progress by viewModel.updateProgress.collectAsStateWithLifecycle()
                update?.let { available ->
                    GlassCard(Modifier.padding(bottom = 8.dp)) {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.update_available, available.version)) },
                            supportingContent = {
                                Text(
                                    when (val current = progress) {
                                        is UpdateProgress.Downloading -> stringResource(R.string.update_downloading, current.percent)
                                        UpdateProgress.NeedsPermission -> stringResource(R.string.update_permission)
                                        UpdateProgress.Installing -> stringResource(R.string.update_installing)
                                        UpdateProgress.Failed -> stringResource(R.string.update_failed)
                                        UpdateProgress.Idle -> stringResource(R.string.update_hint)
                                    },
                                )
                            },
                            leadingContent = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null) },
                            colors = TransparentItem,
                            modifier = Modifier.clickable(onClick = viewModel::installUpdate),
                        )
                    }
                }
            }
            item { SectionHeader(stringResource(SettingsR.string.settings_appearance)) }
            item(key = "appearance") {
                GlassCard {
                    Text(
                        text = stringResource(SettingsR.string.settings_theme),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
                    )
                    THEME_ORDER.forEach { mode ->
                        val selected = state.settings.themeMode == mode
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
                    if (state.settings.themeMode == ThemeMode.PINK) {
                        PalettePicker(
                            selected = state.settings.pastelPalette,
                            customColor = state.settings.customColor,
                            onSelect = { viewModel.setPastelPalette(it) },
                            onCustom = { viewModel.setPastelPalette(PastelPresets.CUSTOM, it) },
                        )
                    }
                    // El tema Rosa tiene su propia paleta: los colores del fondo de pantalla no aplican.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && state.settings.themeMode != ThemeMode.PINK) {
                        ListItem(
                            headlineContent = { Text(stringResource(SettingsR.string.settings_dynamic_color)) },
                            supportingContent = { Text(stringResource(SettingsR.string.settings_dynamic_color_desc)) },
                            trailingContent = {
                                Switch(checked = state.settings.dynamicColor, onCheckedChange = null)
                            },
                            colors = TransparentItem,
                            modifier = Modifier.clickable(role = Role.Switch) {
                                viewModel.setDynamicColor(!state.settings.dynamicColor)
                            },
                        )
                    }
                }
            }

            item(key = "performance") { PerformanceSetting(state.settings.performanceMode, viewModel::setPerformanceMode) }
            item(key = "refresh_rate") { RefreshRateSetting(state.settings.refreshRateHz, viewModel::setRefreshRate) }

            item { SectionHeader(stringResource(SettingsR.string.settings_playback)) }
            item(key = "crossfade") {
                GlassCard {
                    CrossfadeSetting(state.settings.crossfadeSeconds, viewModel::setCrossfadeSeconds)
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.settings_automix)) },
                        supportingContent = { Text(stringResource(SettingsR.string.settings_automix_desc)) },
                        trailingContent = { Switch(checked = state.settings.automix, onCheckedChange = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable(role = Role.Switch) { viewModel.setAutomix(!state.settings.automix) },
                    )
                }
            }

            item { SectionHeader(stringResource(SettingsR.string.settings_audio_quality)) }
            item(key = "audio_quality") {
                GlassCard {
                    AudioQualitySettings(
                        settings = state.settings.streaming,
                        onUpdate = viewModel::updateStreaming,
                        audio = state.settings.audio,
                        onUpdateAudio = viewModel::updateAudio,
                        onOpenEqualizer = onOpenEqualizer,
                        technical = state.settings.technicalMode,
                    )
                }
            }

            item {
                SectionHeader(
                    stringResource(if (state.settings.technicalMode) SettingsR.string.settings_online else R.string.nav_downloads),
                )
            }
            item(key = "online") {
                GlassCard {
                    OnlineSourcesSettings(
                        state.settings.streaming,
                        viewModel::updateStreaming,
                        onOpenDiagnostics,
                        included = viewModel.includedKeys,
                        technical = state.settings.technicalMode,
                    )
                }
            }

            item { SectionHeader(stringResource(SettingsR.string.settings_data_section)) }
            item(key = "your_data") {
                GlassCard {
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.settings_your_data)) },
                        supportingContent = { Text(stringResource(SettingsR.string.settings_your_data_summary)) },
                        leadingContent = { Icon(Icons.Rounded.Insights, contentDescription = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable(onClick = onOpenYourData),
                    )
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.settings_backup)) },
                        supportingContent = { Text(stringResource(SettingsR.string.settings_backup_summary)) },
                        leadingContent = { Icon(Icons.Rounded.Backup, contentDescription = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable(onClick = onOpenYourData),
                    )
                }
            }

            item { SectionHeader(stringResource(SettingsR.string.settings_library)) }
            item(key = "library") {
                GlassCard { LibrarySettings(state, viewModel, onOpenFolders) }
            }

            // Como las opciones de desarrollador de Android: "Avanzado" aparece al tocar 5 veces "Versión" y se va al
            // apagar el modo técnico (los videos ocultos, si siguen encendidos, la mantienen para poder apagarlos).
            if (state.settings.technicalMode || state.settings.hiddenVideos) {
                item { SectionHeader(stringResource(SettingsR.string.settings_advanced)) }
                item(key = "advanced") {
                    GlassCard {
                        ListItem(
                            headlineContent = { Text(stringResource(SettingsR.string.settings_technical_mode)) },
                            supportingContent = { Text(stringResource(SettingsR.string.settings_technical_mode_desc)) },
                            trailingContent = { Switch(checked = state.settings.technicalMode, onCheckedChange = null) },
                            colors = TransparentItem,
                            modifier = Modifier.clickable(role = Role.Switch) { viewModel.setTechnicalMode(!state.settings.technicalMode) },
                        )
                        // Función oculta: solo se ve con el modo técnico (o si ya está encendida, para poder apagarla).
                        if (state.settings.technicalMode || state.settings.hiddenVideos) {
                            ListItem(
                                headlineContent = { Text(stringResource(SettingsR.string.settings_hidden_videos)) },
                                supportingContent = { Text(stringResource(SettingsR.string.settings_hidden_videos_desc)) },
                                leadingContent = { Icon(Icons.Rounded.OndemandVideo, contentDescription = null) },
                                trailingContent = { Switch(checked = state.settings.hiddenVideos, onCheckedChange = null) },
                                colors = TransparentItem,
                                modifier = Modifier.clickable(role = Role.Switch) {
                                    viewModel.setHiddenVideos(!state.settings.hiddenVideos)
                                },
                            )
                            if (state.settings.hiddenVideos) {
                                ListItem(
                                    headlineContent = { Text(stringResource(SettingsR.string.settings_skip_sponsors)) },
                                    supportingContent = { Text(stringResource(SettingsR.string.settings_skip_sponsors_desc)) },
                                    leadingContent = { Icon(Icons.Rounded.FastForward, contentDescription = null) },
                                    trailingContent = { Switch(checked = state.settings.skipSponsors, onCheckedChange = null) },
                                    colors = TransparentItem,
                                    modifier = Modifier.clickable(role = Role.Switch) {
                                        viewModel.setSkipSponsors(!state.settings.skipSponsors)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item { SectionHeader(stringResource(SettingsR.string.settings_about)) }
            item(key = "about") {
                GlassCard {
                    VersionRow(version, technical = state.settings.technicalMode) { viewModel.setTechnicalMode(true) }
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.settings_licenses)) },
                        supportingContent = { Text(stringResource(SettingsR.string.settings_licenses_desc)) },
                        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable(onClick = onOpenLicenses),
                    )
                    // Al final de Ajustes, como en las apps de siempre.
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.privacy_title)) },
                        supportingContent = { Text(stringResource(SettingsR.string.privacy_entry_desc)) },
                        leadingContent = { Icon(Icons.Rounded.PrivacyTip, contentDescription = null) },
                        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable(onClick = onOpenPrivacy),
                    )
                    // Discreto, al final: para cuando algo no funciona (ver feature:report).
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.settings_report)) },
                        supportingContent = { Text(stringResource(SettingsR.string.settings_report_desc)) },
                        leadingContent = { Icon(Icons.Rounded.Feedback, contentDescription = null) },
                        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable(onClick = onOpenReport),
                    )
                }
            }
        }
    }
}

/**
 * "Versión 2.0.0". Cinco toques seguidos encienden el modo técnico (servidores de YouTube, claves, diagnóstico),
 * igual que las opciones de desarrollador de Android; desde el tercero avisa cuántos faltan.
 */
@Composable
private fun VersionRow(version: String, technical: Boolean, onUnlock: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var taps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }
    ListItem(
        headlineContent = { Text(stringResource(SettingsR.string.settings_version, version)) },
        colors = TransparentItem,
        modifier = Modifier.clickable {
            val now = SystemClock.elapsedRealtime()
            taps = if (now - lastTap > TAP_WINDOW_MS) 1 else taps + 1
            lastTap = now
            val message = when {
                technical -> resources.getString(SettingsR.string.settings_technical_already)

                taps >= TAPS_TO_UNLOCK -> {
                    taps = 0
                    onUnlock()
                    resources.getString(SettingsR.string.settings_technical_unlocked)
                }

                taps >= TAPS_BEFORE_HINT -> resources.getQuantityString(
                    SettingsR.plurals.settings_technical_taps_left,
                    TAPS_TO_UNLOCK - taps,
                    TAPS_TO_UNLOCK - taps,
                )

                else -> null
            }
            message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        },
    )
}

private const val TAPS_TO_UNLOCK = 5
private const val TAPS_BEFORE_HINT = 2
private const val TAP_WINDOW_MS = 1_500L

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
    ListItem(
        headlineContent = { Text(stringResource(SettingsR.string.settings_reorder_locked)) },
        supportingContent = { Text(stringResource(SettingsR.string.settings_reorder_locked_desc)) },
        trailingContent = { Switch(checked = state.settings.reorderLocked, onCheckedChange = null) },
        colors = TransparentItem,
        modifier = Modifier.clickable(role = Role.Switch) { viewModel.setReorderLocked(!state.settings.reorderLocked) },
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
private val TransparentItem: ListItemColors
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

/** Frecuencia de la pantalla para la app: 60/90/120 Hz o la máxima; marca las que esta pantalla no alcanza. */
@Composable
private fun RefreshRateSetting(selected: Int, onSelect: (Int) -> Unit) {
    val view = LocalView.current
    val supported = remember(view) {
        view.display?.supportedModes?.map { it.refreshRate.roundToInt() }?.distinct()?.sorted().orEmpty()
    }
    val max = supported.maxOrNull()
    GlassCard(Modifier.padding(top = 12.dp)) {
        Text(
            text = stringResource(R.string.settings_refresh_rate),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
        )
        AppSettings.REFRESH_RATE_OPTIONS.forEach { hz ->
            val title = if (hz == AppSettings.REFRESH_RATE_MAX) {
                stringResource(R.string.settings_refresh_rate_max)
            } else {
                stringResource(R.string.settings_refresh_rate_hz, hz)
            }
            val description = when {
                hz == AppSettings.REFRESH_RATE_MAX && max != null -> stringResource(R.string.settings_refresh_rate_max_desc, max)
                max != null && hz > max -> stringResource(R.string.settings_refresh_rate_unsupported, max)
                hz == AppSettings.DEFAULT_REFRESH_RATE -> stringResource(R.string.settings_refresh_rate_default)
                else -> null
            }
            ListItem(
                headlineContent = { Text(title) },
                supportingContent = description?.let { { Text(it) } },
                leadingContent = { RadioButton(selected = selected == hz, onClick = null) },
                colors = TransparentItem,
                modifier = Modifier.selectable(selected = selected == hz, role = Role.RadioButton, onClick = { onSelect(hz) }),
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
