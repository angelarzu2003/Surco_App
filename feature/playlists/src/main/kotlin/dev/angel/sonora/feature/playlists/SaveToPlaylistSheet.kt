package dev.angel.sonora.feature.playlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.AddToPlaylistResult
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.CollageArtwork
import dev.angel.sonora.core.ui.component.PlaylistDialog
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.playlists.R as PlaylistsR
import kotlinx.coroutines.launch

private data class PendingDuplicates(val playlist: Playlist, val duplicates: Set<TrackId>)

/** Hoja "Guardar en lista": crear una nueva o elegir una existente, con aviso de duplicados. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveToPlaylistSheet(tracks: List<Track>, onDismiss: () -> Unit, viewModel: SaveToPlaylistViewModel = hiltViewModel()) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val messenger = LocalMessenger.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PendingDuplicates?>(null) }
    val trackIds = remember(tracks) { tracks.map { it.id } }

    fun announce(count: Int, playlistName: String) {
        messenger.show(resources.getQuantityString(PlaylistsR.plurals.playlist_added, count, count, playlistName))
    }

    fun addTo(playlist: Playlist, ids: List<TrackId>, allowDuplicates: Boolean) {
        scope.launch {
            when (val result = viewModel.add(playlist.id, ids, allowDuplicates)) {
                is AddToPlaylistResult.Added -> {
                    announce(result.count, playlist.name)
                    onDismiss()
                }

                is AddToPlaylistResult.Duplicates -> pending = PendingDuplicates(playlist, result.duplicateTrackIds)
            }
        }
    }

    SonoraSheet(onDismissRequest = onDismiss) {
        Text(
            text = stringResource(PlaylistsR.string.playlist_save_to),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.navigationBarsPadding()) {
            item(key = "new") {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.playlist_new)) },
                    leadingContent = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { creating = true },
                )
            }
            items(playlists.orEmpty(), key = { it.id.value }) { playlist ->
                ListItem(
                    headlineContent = { Text(playlist.name) },
                    supportingContent = { Text(songCount(playlist.trackCount)) },
                    leadingContent = {
                        val artModifier = Modifier.size(Dimens.RowArtwork)
                        if (playlist.artwork.size >= COLLAGE_SIZE) {
                            CollageArtwork(playlist.artwork, null, artModifier)
                        } else {
                            Artwork(
                                playlist.artwork.firstOrNull(),
                                null,
                                artModifier,
                                placeholder = Icons.AutoMirrored.Rounded.QueueMusic,
                            )
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { addTo(playlist, trackIds, allowDuplicates = false) },
                )
            }
        }
    }

    if (creating) {
        PlaylistDialog(
            title = stringResource(R.string.playlist_new),
            confirmLabel = stringResource(R.string.action_create),
            onConfirm = { name, description ->
                creating = false
                scope.launch {
                    val id = viewModel.create(name, description)
                    viewModel.add(id, trackIds, allowDuplicates = true)
                    announce(trackIds.size, name.trim())
                    onDismiss()
                }
            },
            onDismiss = { creating = false },
        )
    }

    pending?.let { dup ->
        val newOnes = trackIds.filterNot { it in dup.duplicates }
        SonoraDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(PlaylistsR.string.playlist_duplicates_title)) },
            text = {
                Text(
                    pluralStringResource(
                        PlaylistsR.plurals.playlist_duplicates_message,
                        dup.duplicates.size,
                        dup.duplicates.size,
                        dup.playlist.name,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    addTo(dup.playlist, trackIds, allowDuplicates = true)
                }) { Text(stringResource(PlaylistsR.string.action_add_anyway)) }
            },
            dismissButton = {
                if (newOnes.isNotEmpty()) {
                    TextButton(onClick = {
                        pending = null
                        addTo(dup.playlist, newOnes, allowDuplicates = true)
                    }) { Text(stringResource(PlaylistsR.string.action_add_only_new)) }
                } else {
                    TextButton(onClick = { pending = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            },
        )
    }
}

private const val COLLAGE_SIZE = 4
