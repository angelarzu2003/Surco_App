package dev.angel.sonora.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.FolderNode
import dev.angel.sonora.core.domain.model.FolderTree
import dev.angel.sonora.core.ui.folders.MusicFolderSetup
import dev.angel.sonora.core.ui.folders.MusicFoldersSheet
import dev.angel.sonora.core.ui.folders.ReadingProgress
import dev.angel.sonora.core.ui.folders.foldersSummary
import dev.angel.sonora.core.ui.folders.rememberMusicFolderPicker
import dev.angel.sonora.core.ui.folders.rememberPhoneAccessRequest
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.library.R

/**
 * Carpetas: en vez de una lista de rutas, un árbol que se recorre como en el explorador del teléfono, con portadas y nombres
 * legibles ("Music" es "Música"). Sin acceso a la música explica cómo darlo.
 */
@Composable
internal fun FoldersTab(
    viewModel: LibraryViewModel,
    onOpenFolder: (String) -> Unit,
    list: @Composable (items: List<GroupItem>?, onClick: (String) -> Unit) -> Unit,
) {
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val musicFolders by viewModel.musicFolders.collectAsStateWithLifecycle()
    val phoneAccess by viewModel.phoneAccess.collectAsStateWithLifecycle()
    val progress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val pickFolder = rememberMusicFolderPicker(viewModel::addFolder)
    val askPhoneAccess = rememberPhoneAccessRequest(viewModel::rescan)
    var managing by rememberSaveable { mutableStateOf(false) }
    var path by rememberSaveable { mutableStateOf<String?>(null) }

    val tree = remember(folders) { FolderTree.build(folders.orEmpty()) }
    val current = path?.let { FolderTree.find(tree, it) }
    BackHandler(enabled = current != null) {
        val trail = FolderTree.trail(tree, current?.path.orEmpty())
        path = trail.getOrNull(trail.lastIndex - 1)?.path
    }

    if (managing) {
        MusicFoldersSheet(
            folders = musicFolders,
            phoneAccess = phoneAccess,
            progress = progress,
            onAdd = viewModel::addFolder,
            onReplace = viewModel::replaceFolder,
            onRemove = viewModel::removeFolder,
            onRescan = viewModel::rescan,
            onDismiss = { managing = false },
        )
    }

    if (musicFolders.isEmpty() && !phoneAccess && folders.isNullOrEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            MusicFolderSetup(onPickFolder = pickFolder, onUsePhone = askPhoneAccess)
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        // Con acceso a toda la música no hay carpetas que administrar, salvo las que se eligieron a mano.
        val canManage = musicFolders.isNotEmpty() || !phoneAccess
        FoldersHeader(foldersSummary(musicFolders.size, phoneAccess), onManage = { managing = true }.takeIf { canManage })
        progress?.let { ReadingProgress(it, Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp)) }
        if (current != null) {
            Breadcrumbs(
                trail = FolderTree.trail(tree, current.path),
                onOpen = { path = it },
                onUp = {
                    val trail = FolderTree.trail(tree, current.path)
                    path = trail.getOrNull(trail.lastIndex - 1)?.path
                },
            )
            if (current.directCount > 0 && !current.isLeaf) SongsHereRow(current) { onOpenFolder(current.path) }
        }
        val nodes = current?.children ?: tree
        list(
            if (folders == null) null else nodes.map { it.toItem() },
        ) { key ->
            val node = FolderTree.find(tree, key)
            if (node == null || node.isLeaf) onOpenFolder(key) else path = key
        }
    }
}

@Composable
private fun FoldersHeader(summary: String, onManage: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = Dimens.ScreenPadding, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        onManage?.let { TextButton(onClick = it) { Text(stringResource(R.string.folders_manage)) } }
    }
}

/** Dónde estás: se puede saltar a cualquier nivel de arriba. */
@Composable
private fun Breadcrumbs(trail: List<FolderNode>, onOpen: (String?) -> Unit, onUp: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = Dimens.ScreenPadding), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onUp) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.folders_up)) }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                Icons.Rounded.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable { onOpen(null) },
            )
            trail.forEachIndexed { index, node ->
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val last = index == trail.lastIndex
                Text(
                    text = friendlyFolderName(node.name),
                    style = if (last) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                    color = if (last) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (last) Modifier else Modifier.clickable { onOpen(node.path) },
                )
            }
        }
    }
}

/** Una carpeta con música propia y subcarpetas: sus canciones sueltas también se pueden abrir. */
@Composable
private fun SongsHereRow(node: FolderNode, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.folders_songs_here)) },
        supportingContent = { Text(songCount(node.directCount)) },
        leadingContent = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun FolderNode.toItem(): GroupItem {
    val songs = songCount(totalCount)
    val subtitle = if (isLeaf) {
        songs
    } else {
        joinSubtitle(pluralStringResource(R.plurals.count_subfolders, children.size, children.size), songs)
    }
    return GroupItem(path, friendlyFolderName(name), subtitle, artworkUri, folder = true)
}

/** Los nombres que Android pone en inglés, en el idioma de la app; "Music/Discos" se traduce por partes. */
@Composable
private fun friendlyFolderName(name: String): String = name.split('/').map { part ->
    when (part.lowercase()) {
        "music" -> stringResource(R.string.folder_name_music)
        "download", "downloads" -> stringResource(R.string.folder_name_download)
        "recordings" -> stringResource(R.string.folder_name_recordings)
        "podcasts" -> stringResource(R.string.folder_name_podcasts)
        "audiobooks" -> stringResource(R.string.folder_name_audiobooks)
        else -> part
    }
}.joinToString(" / ")
