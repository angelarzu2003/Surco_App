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
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.folders.rememberFilesAccessRequest
import dev.angel.sonora.core.ui.glass.GlassCard
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** "Carpeta Sonora" en Tus datos (ADR 0029): el permiso, dónde van las descargas y guardar ya. */
@HiltViewModel
class DataFolderViewModel @Inject constructor(private val folder: UserDataFolder, private val settings: SettingsRepository) : ViewModel() {

    /** El permiso se da fuera de la app: se vuelve a mirar al regresar. */
    private val _hasAccess = MutableStateFlow(folder.hasAccess)
    val hasAccess: StateFlow<Boolean> = _hasAccess.asStateFlow()

    val downloadsInFolder: StateFlow<Boolean> = settings.settings.map { it.downloadsInSonoraFolder == true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    val historyInFolder: StateFlow<Boolean> = settings.settings.map { it.historyInDataFolder }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), true)

    /** true: guardado; false: no se pudo; null: nada que avisar. */
    private val _saved = MutableStateFlow<Boolean?>(null)
    val saved: StateFlow<Boolean?> = _saved.asStateFlow()

    fun refresh() {
        _hasAccess.value = folder.hasAccess
    }

    fun setDownloadsInFolder(enabled: Boolean) {
        viewModelScope.launch { settings.setDownloadsInSonoraFolder(enabled) }
    }

    /**
     * Al dejar fuera el historial se guarda ya sin él y se borran las copias de `anteriores/`, que todavía lo tenían:
     * si no, apagarlo no quitaba nada de lo ya escrito.
     */
    fun setHistoryInFolder(enabled: Boolean) {
        viewModelScope.launch {
            settings.setHistoryInDataFolder(enabled)
            if (enabled) return@launch
            // Sin espacio o sin permiso las copias se quedan (aún hacen falta) y se avisa; el próximo guardado ya sale
            // sin historial.
            if (saveFolder()) folder.clearPrevious() else _saved.value = false
        }
    }

    fun saveNow() {
        viewModelScope.launch { _saved.value = saveFolder() }
    }

    private suspend fun saveFolder(): Boolean = try {
        folder.save()
        true
    } catch (
        @Suppress("SwallowedException") e: IOException,
    ) {
        false
    }

    fun onSavedShown() {
        _saved.value = null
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
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val ask = rememberFilesAccessRequest(viewModel::refresh)
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    val messenger = LocalMessenger.current
    val resources = LocalResources.current
    LaunchedEffect(saved) {
        val done = saved ?: return@LaunchedEffect
        messenger.show(resources.getString(if (done) R.string.data_folder_saved else R.string.data_folder_save_failed))
        viewModel.onSavedShown()
    }
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    GlassCard {
        ListItem(
            headlineContent = { Text(stringResource(R.string.data_folder_title)) },
            supportingContent = {
                Text(stringResource(if (hasAccess) R.string.data_folder_on else R.string.data_folder_off))
            },
            leadingContent = { Icon(Icons.Rounded.Folder, contentDescription = null) },
            colors = transparent,
            modifier = if (hasAccess) Modifier else Modifier.clickable(onClick = ask),
        )
        if (hasAccess) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.data_folder_downloads)) },
                supportingContent = { Text(stringResource(R.string.data_folder_downloads_hint)) },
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
