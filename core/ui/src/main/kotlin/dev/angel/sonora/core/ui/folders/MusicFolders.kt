package dev.angel.sonora.core.ui.folders

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.angel.sonora.core.domain.model.FolderVolume
import dev.angel.sonora.core.domain.model.MusicFolder
import dev.angel.sonora.core.domain.model.ScanProgress
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.songCount

/** El selector de carpetas abre en Música: es donde está casi siempre. */
private val MUSIC_FOLDER_HINT = "content://com.android.externalstorage.documents/document/primary%3AMusic".toUri()

/** Abre el selector de carpetas del sistema: Sonora solo recibe permiso para la que se elija. */
@Composable
fun rememberMusicFolderPicker(onPicked: (String) -> Unit): () -> Unit {
    val picked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { picked(it.toString()) }
    }
    return remember(launcher) {
        {
            try {
                launcher.launch(MUSIC_FOLDER_HINT)
            } catch (
                // Teléfonos sin selector de documentos (versiones recortadas de Android).
                @Suppress("SwallowedException") e: ActivityNotFoundException,
            ) {
                // No hay nada que abrir: sigue la opción del permiso de música.
            }
        }
    }
}

private val audioPermission: String
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

/**
 * Pide el permiso de Android para ver toda la música del teléfono (opcional: lo normal es elegir carpetas). Si se negó para
 * siempre, Android ya no muestra el diálogo y se abren los ajustes de la app.
 */
@Composable
fun rememberPhoneAccessRequest(onResult: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val result by rememberUpdatedState(onResult)
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        asked = true
        result()
    }
    return {
        if (asked && activity?.shouldShowRequestPermissionRationale(audioPermission) == false) {
            val settings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            context.startActivity(settings)
        } else {
            launcher.launch(audioPermission)
        }
    }
}

/** "2 carpetas", "Toda la música del teléfono" o "Ninguna carpeta elegida". */
@Composable
fun foldersSummary(folders: Int, phoneAccess: Boolean): String = when {
    folders > 0 -> pluralStringResource(R.plurals.count_music_folders, folders, folders)
    phoneAccess -> stringResource(R.string.folders_summary_phone)
    else -> stringResource(R.string.folders_summary_none)
}

/** Las carpetas abiertas a Sonora: agregar, quitar, volver a elegir la que perdió el acceso y buscar canciones nuevas. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicFoldersSheet(
    folders: List<MusicFolder>,
    phoneAccess: Boolean,
    progress: ScanProgress?,
    onAdd: (String) -> Unit,
    onReplace: (old: String, new: String) -> Unit,
    onRemove: (String) -> Unit,
    onRescan: () -> Unit,
    onDismiss: () -> Unit,
) {
    val pickNew = rememberMusicFolderPicker(onAdd)
    var repicking by remember { mutableStateOf<String?>(null) }
    val pickAgain = rememberMusicFolderPicker { uri -> repicking?.let { onReplace(it, uri) } }
    var removing by remember { mutableStateOf<MusicFolder?>(null) }
    val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)

    SonoraSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = stringResource(R.string.folders_manage_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            progress?.let { ReadingProgress(it, Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) }
            folders.forEach { folder ->
                ListItem(
                    headlineContent = { Text(folder.name) },
                    supportingContent = {
                        Text(
                            if (folder.accessLost) {
                                accessLostLabel(folder.volume)
                            } else {
                                joinSubtitle(volumeLabel(folder.volume), songCount(folder.trackCount))
                            },
                            color = if (folder.accessLost) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    leadingContent = {
                        Icon(
                            if (folder.accessLost) Icons.Rounded.Warning else volumeIcon(folder.volume),
                            contentDescription = null,
                            tint = if (folder.accessLost) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (folder.accessLost) {
                                TextButton(onClick = {
                                    repicking = folder.uri
                                    pickAgain()
                                }) { Text(stringResource(R.string.folders_repick)) }
                            }
                            IconButton(onClick = { removing = folder }) {
                                Icon(Icons.Rounded.Delete, stringResource(R.string.folders_remove))
                            }
                        }
                    },
                    colors = itemColors,
                )
            }
            if (phoneAccess) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.folders_phone_row)) },
                    supportingContent = { Text(stringResource(R.string.folders_phone_row_desc)) },
                    leadingContent = { Icon(Icons.Rounded.PhoneAndroid, contentDescription = null) },
                    colors = itemColors,
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.folders_add)) },
                leadingContent = { Icon(Icons.Rounded.Add, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier.clickable(onClick = pickNew),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.folders_rescan)) },
                leadingContent = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier.clickable(enabled = progress == null, onClick = onRescan),
            )
        }
    }

    removing?.let { folder ->
        SonoraDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.folders_remove_title, folder.name)) },
            text = { Text(stringResource(R.string.folders_remove_body)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    onRemove(folder.uri)
                }) { Text(stringResource(R.string.folders_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** Primera vez: explica qué pasa antes de abrir el selector, sin mostrar rutas ni pedir permisos de golpe. */
@Composable
fun MusicFolderSetup(onPickFolder: () -> Unit, onUsePhone: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 32.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            text = stringResource(R.string.folders_setup_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
        )
        Text(
            text = stringResource(R.string.folders_setup_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PrimaryButton(onClick = onUsePhone, modifier = Modifier.padding(top = 24.dp).fillMaxWidth()) {
            Text(stringResource(R.string.folders_setup_phone))
        }
        TextButton(onClick = onPickFolder, modifier = Modifier.padding(top = 4.dp)) {
            Text(stringResource(R.string.folders_setup_pick))
        }
    }
}

/** "Leyendo canciones: 120 de 900" mientras se leen las etiquetas de lo nuevo. */
@Composable
fun ReadingProgress(progress: ScanProgress, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.folders_reading, progress.done, progress.total),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator(
            progress = { if (progress.total > 0) progress.done.toFloat() / progress.total else 0f },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}

@Composable
private fun volumeLabel(volume: FolderVolume): String = stringResource(
    when (volume) {
        FolderVolume.INTERNAL -> R.string.folders_volume_internal
        FolderVolume.SD_CARD -> R.string.folders_volume_sd
        FolderVolume.OTHER -> R.string.folders_volume_other
    },
)

@Composable
private fun accessLostLabel(volume: FolderVolume): String = stringResource(
    if (volume == FolderVolume.SD_CARD) R.string.folders_access_lost_card else R.string.folders_access_lost,
)

private fun volumeIcon(volume: FolderVolume): ImageVector = when (volume) {
    FolderVolume.INTERNAL -> Icons.Rounded.PhoneAndroid
    FolderVolume.SD_CARD -> Icons.Rounded.SdCard
    FolderVolume.OTHER -> Icons.Rounded.Folder
}
