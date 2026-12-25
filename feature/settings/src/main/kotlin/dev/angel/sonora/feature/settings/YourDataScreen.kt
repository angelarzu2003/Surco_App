package dev.angel.sonora.feature.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AnalysisProgress
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.TasteSummary
import dev.angel.sonora.core.domain.recommendation.AnalysisScheduler
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.repository.AutoBackupControl
import dev.angel.sonora.core.domain.repository.BackupSummary
import dev.angel.sonora.core.domain.repository.ExportImportError
import dev.angel.sonora.core.domain.repository.ExportImportState
import dev.angel.sonora.core.domain.repository.LibraryBackup
import dev.angel.sonora.core.domain.repository.SearchHistoryRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.launchOrTell
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.format.backupImportedText
import dev.angel.sonora.core.ui.format.genreName
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.GlassChip
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.feature.settings.R as SettingsR
import java.text.DecimalFormat
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class YourDataUiState(val summary: TasteSummary? = null, val historyPaused: Boolean = false)

sealed interface BackupResult {
    data class Ok(val exported: Boolean, val summary: BackupSummary) : BackupResult

    data object Failed : BackupResult
}

/** "Tus datos" (plan): qué sabe la app de ti, pausar el historial o borrarlo; todo vive en el teléfono. */
@HiltViewModel
class YourDataViewModel @Inject constructor(
    private val recommender: Recommender,
    private val settings: SettingsRepository,
    private val scheduler: AnalysisScheduler,
    private val searches: SearchHistoryRepository,
    private val backup: LibraryBackup,
    private val autoBackup: AutoBackupControl,
) : ViewModel(screenScope()) {

    val autoBackupFolder: StateFlow<String?> = settings.settings.map { it.autoBackupFolder }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** [folder]: URI de árbol con permiso ya guardado; null la apaga. */
    fun setAutoBackupFolder(folder: String?) {
        viewModelScope.launch {
            settings.setAutoBackupFolder(folder)
            autoBackup.schedule(folder != null)
            if (folder != null) autoBackup.runNow()
        }
    }

    fun backupNow() = autoBackup.runNow()

    /** La última "copia ahora" falló: se avisa junto al botón en vez de quedarse callada. */
    val autoBackupFailed: StateFlow<Boolean> = autoBackup.lastRunFailed
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    /** Resultado de exportar o importar la copia de Me gusta y listas (null: nada que avisar). */
    private val _backupResult = MutableStateFlow<BackupResult?>(null)
    val backupResult: StateFlow<BackupResult?> = _backupResult.asStateFlow()

    val canSaveToDevice: Boolean get() = backup.canSaveToDevice

    fun saveBackupToDevice() = runBackup(exported = true) { backup.saveToDevice() }

    fun exportBackup(destination: String) = runBackup(exported = true) { backup.export(destination) }

    fun importBackup(source: String) = runBackup(exported = false) { backup.import(source) }

    fun onBackupResultShown() {
        _backupResult.value = null
    }

    private fun runBackup(exported: Boolean, block: suspend () -> BackupSummary) {
        viewModelScope.launch {
            _backupResult.value = try {
                // Termina aunque salgas de la pantalla: a medias quedaban listas sin crear o una copia incompleta.
                BackupResult.Ok(exported, withContext(NonCancellable) { block() })
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.DATA_SAVE, e)
                BackupResult.Failed
            }
        }
    }

    val uiState: StateFlow<YourDataUiState> = combine(
        recommender.observeSummary(),
        settings.settings.map { it.recommendations.historyPaused },
    ) { summary, paused -> YourDataUiState(summary, paused) }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), YourDataUiState())

    fun setHistoryPaused(paused: Boolean) {
        viewModelScope.launch { settings.updateRecommendations { it.copy(historyPaused = paused) } }
    }

    fun analyzeNow() = scheduler.runNow(retryFailed = true)

    /**
     * Se borra todo aunque salgas de la pantalla. Las búsquedas van primero: lo otro termina rehaciendo las recomendaciones,
     * que tarda, y al salir antes de eso las búsquedas seguían guardadas.
     */
    fun forgetMe() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                try {
                    searches.clearSearches()
                } finally {
                    recommender.forgetMe()
                }
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YourDataRoute(
    onBack: () -> Unit,
    onChangeTaste: () -> Unit,
    viewModel: YourDataViewModel = hiltViewModel(),
    // El mismo que usa la sección de la carpeta: el título de la sección lleva el nombre real ("Surco Exp").
    folder: DataFolderViewModel = hiltViewModel(),
    services: ServiceImportViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val serviceImport by services.state.collectAsStateWithLifecycle()
    val previews by services.previews.collectAsStateWithLifecycle()
    (serviceImport as? ExportImportState.Choosing)?.let { choosing ->
        ImportChoiceSheet(choosing, previews, onPreview = services::preview, onConfirm = services::confirm, onCancel = services::dismiss)
    }
    val pickExport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { services.start(it.toString()) }
    }
    var confirmForget by rememberSaveable { mutableStateOf(false) }
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_MIME)) { uri ->
        uri?.let { viewModel.exportBackup(it.toString()) }
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importBackup(it.toString()) }
    }
    val context = LocalContext.current
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        // El permiso sobre la carpeta se guarda para que el trabajo semanal pueda escribir sin preguntar.
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        viewModel.setAutoBackupFolder(uri.toString())
    }
    val autoFolder by viewModel.autoBackupFolder.collectAsStateWithLifecycle()
    val autoBackupFailed by viewModel.autoBackupFailed.collectAsStateWithLifecycle()
    val backupResult by viewModel.backupResult.collectAsStateWithLifecycle()
    val messenger = LocalMessenger.current
    val resources = LocalResources.current
    LaunchedEffect(backupResult) {
        val result = backupResult ?: return@LaunchedEffect
        messenger.show(
            when (result) {
                BackupResult.Failed -> resources.getString(R.string.backup_failed)

                is BackupResult.Ok -> if (result.exported) {
                    resources.getString(SettingsR.string.backup_exported, result.summary.likes, result.summary.playlists)
                } else {
                    resources.backupImportedText(result.summary)
                }
            },
        )
        viewModel.onBackupResultShown()
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(SettingsR.string.your_data_title)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        val summary = state.summary
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item {
                Text(
                    stringResource(SettingsR.string.your_data_private),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            if (summary != null) {
                item(key = "counts") { GlassCard { Counts(summary) } }
                item { SectionHeader(stringResource(SettingsR.string.your_data_clusters)) }
                item(key = "clusters") { GlassCard { Clusters(summary) } }
                item { SectionHeader(stringResource(SettingsR.string.your_data_analysis)) }
                item(key = "analysis") { GlassCard { Analysis(summary.analysis, viewModel::analyzeNow) } }
            }
            item { SectionHeader(stringResource(SettingsR.string.data_folder_title, folder.folderName)) }
            item(key = "data-folder") { DataFolderSection(folder) }
            item { SectionHeader(stringResource(SettingsR.string.your_data_controls)) }
            item(key = "controls") {
                GlassCard {
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.your_data_pause)) },
                        supportingContent = { Text(stringResource(SettingsR.string.your_data_pause_hint)) },
                        trailingContent = { Switch(checked = state.historyPaused, onCheckedChange = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable(role = Role.Switch) { viewModel.setHistoryPaused(!state.historyPaused) },
                    )
                    // Copia de Me gusta y listas: para pasarlos a la versión experimental, de vuelta, o a otro teléfono.
                    if (viewModel.canSaveToDevice) {
                        ListItem(
                            headlineContent = { Text(stringResource(SettingsR.string.backup_save_device)) },
                            supportingContent = { Text(stringResource(SettingsR.string.backup_save_device_desc)) },
                            leadingContent = { Icon(Icons.Rounded.Backup, contentDescription = null) },
                            colors = TransparentItem,
                            modifier = Modifier.clickable(onClick = viewModel::saveBackupToDevice),
                        )
                    }
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.backup_export)) },
                        supportingContent = { Text(stringResource(SettingsR.string.backup_export_desc)) },
                        leadingContent = { Icon(Icons.Rounded.Upload, contentDescription = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable { exportFile.launchOrTell(context, BACKUP_FILE_NAME) },
                    )
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.backup_auto)) },
                        supportingContent = {
                            Text(
                                autoFolder?.let { stringResource(SettingsR.string.backup_auto_on, folderName(it)) }
                                    ?: stringResource(SettingsR.string.backup_auto_off),
                            )
                        },
                        leadingContent = { Icon(Icons.Rounded.Schedule, contentDescription = null) },
                        trailingContent = { Switch(checked = autoFolder != null, onCheckedChange = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable(role = Role.Switch) {
                            if (autoFolder == null) pickFolder.launchOrTell(context, null) else viewModel.setAutoBackupFolder(null)
                        },
                    )
                    if (autoFolder != null) {
                        ListItem(
                            headlineContent = { Text(stringResource(SettingsR.string.backup_now)) },
                            supportingContent = if (autoBackupFailed) {
                                { Text(stringResource(SettingsR.string.backup_auto_failed), color = MaterialTheme.colorScheme.error) }
                            } else {
                                null
                            },
                            leadingContent = { Icon(Icons.Rounded.Backup, contentDescription = null) },
                            colors = TransparentItem,
                            modifier = Modifier.clickable(onClick = viewModel::backupNow),
                        )
                    }
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.backup_import)) },
                        leadingContent = { Icon(Icons.Rounded.Download, contentDescription = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable {
                            importFile.launchOrTell(context, arrayOf(BACKUP_MIME, "text/plain", "application/octet-stream"))
                        },
                    )
                    ServiceImportItem(serviceImport, onPick = {
                        pickExport.launchOrTell(context, EXPORT_MIMES)
                    }, onDismiss = services::dismiss)
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.your_data_change_taste)) },
                        leadingContent = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        colors = TransparentItem,
                        modifier = Modifier.clickable(onClick = onChangeTaste),
                    )
                    ListItem(
                        headlineContent = {
                            Text(stringResource(SettingsR.string.your_data_forget), color = MaterialTheme.colorScheme.error)
                        },
                        leadingContent = {
                            Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        },
                        colors = TransparentItem,
                        modifier = Modifier.clickable { confirmForget = true },
                    )
                }
            }
        }
    }
    if (confirmForget) {
        SonoraDialog(
            onDismissRequest = { confirmForget = false },
            title = { TopBarTitle(stringResource(SettingsR.string.your_data_forget_title)) },
            text = { Text(stringResource(SettingsR.string.your_data_forget_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmForget = false
                    viewModel.forgetMe()
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Counts(summary: TasteSummary) {
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Count(summary.playEvents, stringResource(SettingsR.string.your_data_events))
        Count(summary.likes, stringResource(SettingsR.string.your_data_likes))
        Count(summary.dislikes, stringResource(SettingsR.string.your_data_dislikes))
    }
}

@Composable
private fun Count(value: Int, label: String) {
    Column {
        Text("$value", style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Clusters(summary: TasteSummary) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (summary.clusters.isEmpty()) {
            Text(stringResource(SettingsR.string.your_data_no_clusters), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        summary.clusters.forEachIndexed { index, cluster ->
            Column {
                Text(
                    stringResource(R.string.home_mix_number, index + 1) + " · " + cluster.label,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    stringResource(SettingsR.string.your_data_cluster_weight, DecimalFormat("0.#").format(cluster.weight)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (summary.topArtists.isNotEmpty()) {
            Text(stringResource(SettingsR.string.your_data_top_artists), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                summary.topArtists.forEach { GlassChip(selected = false, onClick = {}, label = it) }
            }
        }
        if (summary.seeds.isNotEmpty()) {
            Text(stringResource(SettingsR.string.your_data_seeds), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                summary.seeds.forEach { seed ->
                    val label = if (seed.kind == TasteSeed.Kind.GENRE) genreName(seed.value) else seed.value
                    GlassChip(selected = true, onClick = {}, label = label)
                }
            }
        }
    }
}

@Composable
private fun Analysis(progress: AnalysisProgress, onAnalyzeNow: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(SettingsR.string.your_data_analysis_progress, progress.analyzed, progress.total))
        LinearProgressIndicator(
            progress = { if (progress.total == 0) 0f else (progress.analyzed + progress.failed).toFloat() / progress.total },
            modifier = Modifier.fillMaxWidth(),
        )
        if (progress.failed > 0) {
            Text(
                pluralStringResource(SettingsR.plurals.your_data_analysis_failed, progress.failed, progress.failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stringResource(SettingsR.string.your_data_analysis_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Siempre visible: también analiza las canciones en línea que ya sonaron y reintenta las que fallaron.
        LiquidButton(onClick = onAnalyzeNow) { Text(stringResource(SettingsR.string.your_data_analyze_now)) }
    }
}

private const val BACKUP_MIME = "application/json"

/** El .zip de Google Takeout o de Spotify (algunos exploradores lo marcan como binario); también un CSV o JSON suelto. */
private val EXPORT_MIMES =
    arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "text/csv", "application/json")

/** "Importar de YouTube Music o Spotify": la fila dice cómo va y, al terminar, qué se importó (tocar el aviso lo quita). */
@Composable
private fun ServiceImportItem(state: ExportImportState, onPick: () -> Unit, onDismiss: () -> Unit) {
    val busy = state is ExportImportState.Reading || state is ExportImportState.Matching
    val status: String? = when (state) {
        ExportImportState.Idle -> null

        ExportImportState.Reading -> stringResource(SettingsR.string.service_import_reading)

        is ExportImportState.Choosing -> stringResource(SettingsR.string.service_import_choosing)

        is ExportImportState.Matching -> stringResource(SettingsR.string.service_import_matching, state.done, state.total)

        is ExportImportState.Done -> stringResource(
            SettingsR.string.service_import_done,
            state.songs,
            state.total,
            state.playlists,
            state.liked,
            state.plays,
        )

        is ExportImportState.Failed -> stringResource(
            when (state.reason) {
                ExportImportError.NOT_AN_EXPORT -> SettingsR.string.service_import_not_export
                ExportImportError.UNREADABLE -> SettingsR.string.service_import_unreadable
                ExportImportError.OFFLINE -> SettingsR.string.service_import_offline
                ExportImportError.EMPTY -> SettingsR.string.service_import_empty
            },
        )
    }
    ListItem(
        headlineContent = { Text(stringResource(SettingsR.string.service_import)) },
        supportingContent = {
            val failed = state is ExportImportState.Failed
            Text(
                status ?: stringResource(SettingsR.string.service_import_desc),
                color = if (failed) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
        },
        leadingContent = { Icon(Icons.Rounded.LibraryAdd, contentDescription = null) },
        colors = TransparentItem,
        modifier = Modifier.clickable(enabled = !busy) {
            if (state is ExportImportState.Done || state is ExportImportState.Failed) onDismiss()
            onPick()
        },
    )
}
private const val BACKUP_FILE_NAME = "surco-respaldo.json"

/** "primary:Música/Respaldos" → "Música/Respaldos": lo legible de la carpeta elegida. */
private fun folderName(treeUri: String): String = Uri.decode(treeUri.substringAfterLast("/tree/")).substringAfter(':').ifBlank { "/" }
