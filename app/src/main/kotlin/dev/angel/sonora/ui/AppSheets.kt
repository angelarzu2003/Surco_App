package dev.angel.sonora.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.MenuAction
import dev.angel.sonora.core.ui.actions.TrackActions
import dev.angel.sonora.feature.player.PlayerViewModel
import dev.angel.sonora.feature.player.PlayingQualitySheet
import dev.angel.sonora.feature.playlists.SaveToPlaylistSheet
import dev.angel.sonora.feature.settings.ServiceImportSheet

internal data class MenuRequest(val track: Track, val extras: List<MenuAction>)

/** Las hojas y cuadros que se abren desde cualquier pantalla: null (o false), cerrados. */
@Stable
internal class AppSheets(link: MutableState<String?>, file: MutableState<String?>) {
    /** El menú ⋮ de una canción. */
    var menu by mutableStateOf<MenuRequest?>(null)

    /** "Guardar en una lista". */
    var save by mutableStateOf<List<Track>?>(null)

    /** "Borrar del teléfono". */
    var delete by mutableStateOf<List<Track>?>(null)

    /** "Elegir carátula" (menú ⋮ o el aviso de "no se encontró"). */
    var artworkPicker by mutableStateOf<Track?>(null)

    /** "Editar datos…" de una canción del teléfono. */
    var editing by mutableStateOf<Track?>(null)

    /** "Corregir datos" con lo que reconoce el catálogo. */
    var tagFix by mutableStateOf<Track?>(null)

    /** La calidad de lo que suena. */
    var playingQuality by mutableStateOf(false)

    /** "Importar desde un enlace": "" para pegarlo; si no, el enlace compartido. Sobrevive a girar el teléfono. */
    var linkImport by link

    /** "Importar de otra app": "" para ver cómo se hace; si no, el archivo ya elegido. También sobrevive a girar. */
    var fileImport by file
}

@Composable
internal fun rememberAppSheets(): AppSheets {
    val link = rememberSaveable { mutableStateOf<String?>(null) }
    val file = rememberSaveable { mutableStateOf<String?>(null) }
    return remember(link, file) { AppSheets(link, file) }
}

/** Dibuja las hojas abiertas de [sheets]. */
@Composable
internal fun AppSheetsHost(
    sheets: AppSheets,
    actions: TrackActions,
    links: AppLinks,
    viewModel: TrackActionsViewModel,
    player: PlayerViewModel,
) {
    if (sheets.playingQuality) {
        PlayingQualitySheet(player, onFindBetter = links::qualityOptions, onDismiss = { sheets.playingQuality = false })
    }
    sheets.menu?.let { TrackMenu(it, sheets, actions, links, viewModel, player) }
    sheets.tagFix?.let { TagFixSheet(it, onDismiss = { sheets.tagFix = null }) }
    ArtworkAndDataSheets(sheets)
    sheets.fileImport?.let { file ->
        ServiceImportSheet(
            initialFile = file.ifEmpty { null },
            onDismiss = { sheets.fileImport = null },
            onOpenPlaylist = links::playlist,
        )
    }
    sheets.save?.let { tracks -> SaveToPlaylistSheet(tracks = tracks, onDismiss = { sheets.save = null }) }
    sheets.delete?.let { tracks ->
        DeleteFromDevice(tracks) { deleted ->
            sheets.delete = null
            if (deleted) viewModel.onDeletedFromDevice(tracks)
        }
    }
}

/** El menú ⋮. Lo que cambia el archivo (datos, carátula, borrar) solo sale en las canciones del teléfono. */
@Composable
private fun TrackMenu(
    request: MenuRequest,
    sheets: AppSheets,
    actions: TrackActions,
    links: AppLinks,
    viewModel: TrackActionsViewModel,
    player: PlayerViewModel,
) {
    val track = request.track
    val download by remember(track.id) { viewModel.observeDownload(track) }.collectAsStateWithLifecycle(null)
    val reason by produceState<RecommendationReason?>(null, track.id) { value = viewModel.reason(track) }
    val playing by player.displayTrack.collectAsStateWithLifecycle()
    TrackMenuSheet(
        track = track,
        extraActions = request.extras,
        onDismiss = { sheets.menu = null },
        onPlayNext = { actions.playNext(listOf(track)) },
        onAddToQueue = { actions.addToQueue(listOf(track)) },
        onSaveToPlaylist = { actions.saveToPlaylist(listOf(track)) },
        onToggleLike = { actions.toggleLike(track) },
        onGoToAlbum = track.albumId?.let { albumId -> { links.album(albumId) } },
        // El artista de una canción en línea no está en la biblioteca; su vista quedaría vacía.
        onGoToArtist = track.artist.takeIf { it.isNotEmpty() && !track.isRemote }?.let { artist -> { links.artist(artist) } },
        download = download,
        onDownload = { actions.download(listOf(track)) },
        onRemoveDownload = { actions.removeDownload(track) },
        onQualityOptions = { links.qualityOptions(track) },
        onStartRadio = { actions.startRadio(track) },
        onPlayingQuality = if (playing?.id == track.id) ({ sheets.playingQuality = true }) else null,
        onFixTags = if (track.isRemote) null else ({ sheets.tagFix = track }),
        onFindArtwork = if (track.isRemote) null else ({ viewModel.findArtwork(track) }),
        onPickArtwork = if (track.isRemote) null else ({ sheets.artworkPicker = track }),
        onEditInfo = if (track.isRemote) null else ({ sheets.editing = track }),
        onDeleteFromDevice = if (track.isRemote) null else ({ actions.deleteFromDevice(listOf(track)) }),
        onBlockArtist = track.artist.takeIf { it.isNotBlank() }?.let { artist -> { viewModel.blockArtist(artist) } },
        reason = reason,
    )
}

@Composable
private fun ArtworkAndDataSheets(sheets: AppSheets) {
    val messenger = LocalMessenger.current
    sheets.editing?.let { track ->
        val savedText = stringResource(R.string.edit_track_saved)
        EditTrackDialog(
            track = track,
            onDismiss = { sheets.editing = null },
            onSaved = {
                sheets.editing = null
                messenger.show(savedText)
            },
        )
    }
    sheets.artworkPicker?.let { track ->
        val chosenText = stringResource(R.string.artwork_found, track.title)
        ArtworkPickerSheet(
            track = track,
            onDone = { chosen ->
                sheets.artworkPicker = null
                if (chosen) messenger.show(chosenText)
            },
        )
    }
}
