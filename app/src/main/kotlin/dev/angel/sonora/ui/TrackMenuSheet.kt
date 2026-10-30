package dev.angel.sonora.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.MenuAction
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.qualityDescription
import dev.angel.sonora.core.ui.format.reasonText
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.component.SonoraSheet
import androidx.compose.material.icons.rounded.Edit

/** Menú ⋮ de una canción. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackMenuSheet(
    track: Track,
    extraActions: List<MenuAction>,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onSaveToPlaylist: () -> Unit,
    onToggleLike: () -> Unit,
    onGoToAlbum: (() -> Unit)?,
    onGoToArtist: (() -> Unit)?,
    download: Download?,
    onDownload: () -> Unit,
    onRemoveDownload: () -> Unit,
    onQualityOptions: () -> Unit,
    onStartRadio: () -> Unit,
    /** Solo canciones del teléfono: reconocerlas por su huella acústica y corregir sus etiquetas. */
    onFixTags: (() -> Unit)? = null,
    /** Solo canciones del teléfono: buscar su carátula en internet por el nombre, descargarla y ligarla. */
    onFindArtwork: (() -> Unit)? = null,
    onPickArtwork: (() -> Unit)? = null,
    onEditInfo: (() -> Unit)? = null,
    /** Solo canciones del teléfono: borrar el archivo (p. ej. notas de voz que se colaron en la biblioteca). */
    onDeleteFromDevice: (() -> Unit)? = null,
    /** Si la canción vino del recomendador, por qué (se muestra bajo el título). */
    reason: RecommendationReason? = null,
) {
    SonoraSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            ListItem(
                headlineContent = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(
                        joinSubtitle(artistOrUnknown(track.artist), qualityDescription(track, null)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingContent = { Artwork(track.artworkUri, null, Modifier.size(Dimens.RowArtwork)) },
                overlineContent = reason?.let {
                    { Text(stringResource(R.string.recommended_because, reasonText(it)), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                },
            )
            HorizontalDivider()
            fun close(action: () -> Unit): () -> Unit = {
                onDismiss()
                action()
            }
            // Lo propio de donde se abrió (mover, quitar de la lista) va primero: es a lo que se vino.
            extraActions.forEach { MenuRow(it.icon, it.label, close(it.onClick)) }
            if (extraActions.isNotEmpty()) HorizontalDivider()
            MenuRow(Icons.Rounded.Radio, stringResource(R.string.action_start_radio), close(onStartRadio))
            MenuRow(Icons.Rounded.SkipNext, stringResource(R.string.action_play_next), close(onPlayNext))
            MenuRow(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.action_add_to_queue), close(onAddToQueue))
            MenuRow(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.action_save_to_playlist), close(onSaveToPlaylist))
            if (track.liked) {
                MenuRow(Icons.Rounded.Favorite, stringResource(R.string.action_unlike), close(onToggleLike))
            } else {
                MenuRow(Icons.Rounded.FavoriteBorder, stringResource(R.string.action_like), close(onToggleLike))
            }
            // Solo las canciones en línea se descargan; los archivos locales ya están en el teléfono.
            if (track.isRemote) {
                when (download?.state) {
                    null, DownloadState.FAILED ->
                        MenuRow(Icons.Rounded.Download, stringResource(R.string.action_download), close(onDownload))

                    DownloadState.QUEUED, DownloadState.RUNNING ->
                        MenuRow(Icons.Rounded.Downloading, stringResource(R.string.download_running), close(onRemoveDownload))

                    DownloadState.DONE ->
                        MenuRow(Icons.Rounded.DownloadDone, stringResource(R.string.action_remove_download), close(onRemoveDownload))
                }
            }
            // Todas las versiones encontradas de esta canción, de mayor a menor calidad, con su peso.
            MenuRow(Icons.Rounded.HighQuality, stringResource(R.string.action_quality_options), close(onQualityOptions))
            onFixTags?.let { MenuRow(Icons.Rounded.AutoFixHigh, stringResource(R.string.tags_title), close(it)) }
            onFindArtwork?.let { MenuRow(Icons.Rounded.ImageSearch, stringResource(R.string.action_find_artwork), close(it)) }
            onPickArtwork?.let { MenuRow(Icons.Rounded.Image, stringResource(R.string.artwork_picker_title), close(it)) }
            onEditInfo?.let { MenuRow(Icons.Rounded.Edit, stringResource(R.string.edit_track_title), close(it)) }
            onGoToAlbum?.let { MenuRow(Icons.Rounded.Album, stringResource(R.string.action_go_to_album), close(it)) }
            onGoToArtist?.let { MenuRow(Icons.Rounded.Person, stringResource(R.string.action_go_to_artist), close(it)) }
            onDeleteFromDevice?.let {
                MenuRow(Icons.Rounded.DeleteForever, stringResource(R.string.action_delete_from_device), close(it), destructive = true)
            }
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit, destructive: Boolean = false) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified
    ListItem(
        headlineContent = { Text(label, color = tint) },
        leadingContent = { Icon(icon, contentDescription = null, tint = if (destructive) tint else LocalContentColor.current) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
