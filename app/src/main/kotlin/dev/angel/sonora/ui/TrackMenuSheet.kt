package dev.angel.sonora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.MenuAction
import dev.angel.sonora.core.ui.actions.withTouch
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.qualityDescription
import dev.angel.sonora.core.ui.format.reasonText
import dev.angel.sonora.core.ui.share.rememberShareSong
import dev.angel.sonora.core.ui.theme.Dimens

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
    /** Solo la canción que suena: su formato real, de dónde viene y por dónde sale. */
    onPlayingQuality: (() -> Unit)? = null,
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
    /** "No recomendar a <artista>": deja de salir en Inicio, mixes y radios. */
    onBlockArtist: (() -> Unit)? = null,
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
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            fun close(action: () -> Unit): () -> Unit = {
                onDismiss()
                action()
            }
            val like = withTouch(HapticFeedbackType.Confirm, close(onToggleLike))
            // Acciones rápidas arriba: lo más usado y, sobre todo, BORRAR a la vista (no hasta abajo del menú).
            val downloaded = track.isRemote && download?.state == DownloadState.DONE
            Row(
                // Todos tan altos como el que lleva dos renglones.
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickAction(Icons.Rounded.SkipNext, stringResource(R.string.action_play_next), close(onPlayNext))
                if (track.liked) {
                    QuickAction(Icons.Rounded.Favorite, stringResource(R.string.action_unlike), like)
                } else {
                    QuickAction(Icons.Rounded.FavoriteBorder, stringResource(R.string.action_like), like)
                }
                QuickAction(
                    Icons.AutoMirrored.Rounded.PlaylistAdd,
                    stringResource(R.string.action_save_to_playlist_short),
                    close(onSaveToPlaylist),
                )
                when {
                    onDeleteFromDevice != null ->
                        QuickAction(
                            Icons.Rounded.DeleteForever,
                            stringResource(R.string.action_delete),
                            close(onDeleteFromDevice),
                            destructive = true,
                        )

                    downloaded ->
                        QuickAction(
                            Icons.Rounded.Delete,
                            stringResource(R.string.action_delete_download_short),
                            close(onRemoveDownload),
                            destructive = true,
                        )
                }
            }
            HorizontalDivider()
            // Lo propio de donde se abrió (mover, quitar de la lista) va primero: es a lo que se vino.
            extraActions.forEach { MenuRow(it.icon, it.label, close(it.onClick)) }
            if (extraActions.isNotEmpty()) HorizontalDivider()
            // Todas las versiones encontradas de esta canción, de mayor a menor calidad, con su peso.
            MenuRow(Icons.Rounded.HighQuality, stringResource(R.string.action_quality_options), close(onQualityOptions))
            onPlayingQuality?.let { MenuRow(Icons.Rounded.GraphicEq, stringResource(R.string.action_playing_quality), close(it)) }
            MenuRow(Icons.Rounded.Radio, stringResource(R.string.action_start_radio), close(onStartRadio))
            // Pregunta con quién: con Surco (un código de Surco) o con cualquiera (su enlace de YouTube Music).
            val share = rememberShareSong()
            MenuRow(Icons.Rounded.Share, stringResource(R.string.action_share), close { share(track) })
            MenuRow(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.action_add_to_queue), close(onAddToQueue))
            // Solo las canciones en línea se descargan; los archivos locales ya están en el teléfono.
            if (track.isRemote) {
                when (download?.state) {
                    null, DownloadState.FAILED ->
                        MenuRow(Icons.Rounded.Download, stringResource(R.string.action_download), close(onDownload))

                    // Esperando (al cargador, al Wi-Fi o su turno): lo que se pide a mano no espera al cargador.
                    DownloadState.QUEUED -> {
                        MenuRow(Icons.Rounded.Download, stringResource(R.string.action_download_now), close(onDownload))
                        MenuRow(Icons.Rounded.Close, stringResource(R.string.action_cancel_download), close(onRemoveDownload))
                    }

                    // Antes decía "Descargando…" y al tocarlo se cancelaba sin avisar.
                    DownloadState.RUNNING ->
                        MenuRow(Icons.Rounded.Close, stringResource(R.string.action_cancel_download), close(onRemoveDownload))

                    // "Borrar descarga" ya está arriba, en las acciones rápidas.
                    DownloadState.DONE -> Unit
                }
            }
            onFixTags?.let { MenuRow(Icons.Rounded.AutoFixHigh, stringResource(R.string.tags_title), close(it)) }
            onFindArtwork?.let { MenuRow(Icons.Rounded.ImageSearch, stringResource(R.string.action_find_artwork), close(it)) }
            onPickArtwork?.let { MenuRow(Icons.Rounded.Image, stringResource(R.string.artwork_picker_title), close(it)) }
            onEditInfo?.let { MenuRow(Icons.Rounded.Edit, stringResource(R.string.edit_track_title), close(it)) }
            onGoToAlbum?.let { MenuRow(Icons.Rounded.Album, stringResource(R.string.action_go_to_album), close(it)) }
            onGoToArtist?.let { MenuRow(Icons.Rounded.Person, stringResource(R.string.action_go_to_artist), close(it)) }
            onBlockArtist?.let {
                MenuRow(Icons.Rounded.Block, stringResource(R.string.action_block_artist, track.artist), close(it))
            }
        }
    }
}

/**
 * Botón cuadrado de la fila de acciones rápidas del menú (ícono grande + texto corto). El texto va hasta en dos renglones:
 * en uno se leía "Reproducir si…" y "Borrar desc…".
 */
@Composable
private fun RowScope.QuickAction(icon: ImageVector, label: String, onClick: () -> Unit, destructive: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val container = if (destructive) colors.errorContainer else colors.surfaceContainerHighest
    val content = if (destructive) colors.onErrorContainer else colors.onSurface
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = content)
        Text(
            label,
            color = content,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit, destructive: Boolean = false) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified
    ListItem(
        headlineContent = { Text(label, color = tint) },
        leadingContent = { Icon(icon, contentDescription = null, tint = if (destructive) tint else LocalContentColor.current) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
