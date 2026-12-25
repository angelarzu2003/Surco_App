package dev.angel.sonora.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.folders.rememberFilesAccessRequest
import dev.angel.sonora.core.ui.glass.GlassCard
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lo que se avisa abajo de la pantalla después de guardar o de quitar el historial. */
enum class FolderNotice { SAVED, SAVE_FAILED, HISTORY_REMOVED }

/** "Carpeta Surco" en Tus datos (ADR 0029): el permiso, dónde van las descargas y guardar ya. */
@HiltViewModel
class DataFolderViewModel @Inject constructor(private val folder: UserDataFolder, private val settings: SettingsRepository) :
    ViewModel(screenScope()) {

    /** El permiso se da fuera de la app: se vuelve a mirar al regresar. */
    private val _hasAccess = MutableStateFlow(folder.hasAccess)
    val hasAccess: StateFlow<Boolean> = _hasAccess.asStateFlow()

    val downloadsInFolder: StateFlow<Boolean> = settings.settings.map { it.downloadsShared }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    val historyInFolder: StateFlow<Boolean> = settings.settings.map { it.historyInDataFolder }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), true)

    /** El nombre real de la carpeta ("Surco" o "Surco Exp"): los textos lo muestran tal cual. */
    val folderName: String get() = folder.folderName

    /** null: nada que avisar. */
    private val _notice = MutableStateFlow<FolderNotice?>(null)
    val notice: StateFlow<FolderNotice?> = _notice.asStateFlow()

    fun refresh() {
        _hasAccess.value = folder.hasAccess
    }

    fun setDownloadsInFolder(enabled: Boolean) {
        viewModelScope.launch { settings.setDownloadsInSonoraFolder(enabled) }
    }

    /**
     * Al dejar fuera el historial se guarda ya sin él y se borran las copias de `anteriores/`, que todavía lo tenían:
     * si no, apagarlo no quitaba nada de lo ya escrito. Termina aunque salgas de la pantalla, por lo mismo.
     */
    fun setHistoryInFolder(enabled: Boolean) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                settings.setHistoryInDataFolder(enabled)
                if (!enabled) _notice.value = removeHistory()
            }
        }
    }

    /**
     * Sin espacio o sin permiso las copias se quedan (aún hacen falta) y se avisa; el próximo guardado ya sale sin
     * historial. Si salió bien también se dice: apagarlo borra cosas y no se veía ningún cambio.
     */
    private suspend fun removeHistory(): FolderNotice {
        if (!saveFolder()) return FolderNotice.SAVE_FAILED
        folder.clearPrevious()
        return FolderNotice.HISTORY_REMOVED
    }

    fun saveNow() {
        viewModelScope.launch { _notice.value = if (saveFolder()) FolderNotice.SAVED else FolderNotice.SAVE_FAILED }
    }

    private suspend fun saveFolder(): Boolean = nullOnFault(ErrorCode.DATA_SAVE) { folder.save() } != null

    fun onNoticeShown() {
        _notice.value = null
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

@Composable
internal fun DataFolderSection(viewModel: DataFolderViewModel = hiltViewModel()) {
    val hasAccess by viewModel.hasAccess.collectAsStateWithLifecycle()
    val downloads by viewModel.downloadsInFolder.collectAsStateWithLifecycle()
    val history by viewModel.historyInFolder.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val name = viewModel.folderName
    val ask = rememberFilesAccessRequest(viewModel::refresh)
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    val messenger = LocalMessenger.current
    val resources = LocalResources.current
    LaunchedEffect(notice) {
        val shown = notice ?: return@LaunchedEffect
        messenger.show(
            when (shown) {
                FolderNotice.SAVED -> resources.getString(R.string.data_folder_saved, name)
                FolderNotice.SAVE_FAILED -> resources.getString(R.string.data_folder_save_failed)
                FolderNotice.HISTORY_REMOVED -> resources.getString(R.string.data_folder_history_removed)
            },
        )
        viewModel.onNoticeShown()
    }
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    GlassCard {
        ListItem(
            headlineContent = { Text(stringResource(R.string.data_folder_auto)) },
            supportingContent = {
                Text(if (hasAccess) stringResource(R.string.data_folder_on, name) else stringResource(R.string.data_folder_off))
            },
            leadingContent = { Icon(Icons.Rounded.Folder, contentDescription = null) },
            colors = transparent,
            modifier = if (hasAccess) Modifier else Modifier.clickable(onClick = ask),
        )
        if (hasAccess) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.data_folder_downloads, name)) },
                supportingContent = { Text(stringResource(R.string.data_folder_downloads_hint, name)) },
                leadingContent = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null) },
                trailingContent = { Switch(checked = downloads, onCheckedChange = null) },
                colors = transparent,
                modifier = Modifier.clickable(role = Role.Switch) { viewModel.setDownloadsInFolder(!downloads) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.data_folder_history)) },
                supportingContent = { Text(stringResource(R.string.data_folder_history_hint)) },
                leadingContent = { Icon(Icons.Rounded.History, contentDescription = null) },
                trailingContent = { Switch(checked = history, onCheckedChange = null) },
                colors = transparent,
                modifier = Modifier.clickable(role = Role.Switch) { viewModel.setHistoryInFolder(!history) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.data_folder_save_now)) },
                leadingContent = { Icon(Icons.Rounded.Save, contentDescription = null) },
                colors = transparent,
                modifier = Modifier.clickable(onClick = viewModel::saveNow),
            )
        }
    }
}
