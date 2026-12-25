package dev.angel.sonora.feature.library

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalReorderLocked
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.moveActions
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.FastScrollbar
import dev.angel.sonora.core.ui.component.FoundInList
import dev.angel.sonora.core.ui.component.PlayShuffleButtons
import dev.angel.sonora.core.ui.component.SearchInListButton
import dev.angel.sonora.core.ui.component.SearchInListField
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonCollection
import dev.angel.sonora.core.ui.component.StayBelowWhileDragging
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.component.rememberSearchInList
import dev.angel.sonora.core.ui.component.withTextBelow
import dev.angel.sonora.core.ui.flight.CoverKey
import dev.angel.sonora.core.ui.flight.CoverRole
import dev.angel.sonora.core.ui.flight.travellingCover
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.format.songDuration
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.library.R as LibraryR
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionRoute(onBack: () -> Unit, onOpenAlbum: (Long) -> Unit = {}, viewModel: CollectionViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val downloadAll by viewModel.downloadAll.collectAsStateWithLifecycle()
    val title = state.title ?: when (state.type) {
        CollectionType.LIKED -> stringResource(LibraryR.string.library_liked_songs)
        CollectionType.ARTIST -> stringResource(R.string.unknown_artist)
        else -> stringResource(R.string.unknown_album)
    }
    val actions = LocalTrackActions.current
    val search = rememberSearchInList()

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { if (search.isOpen) SearchInListField(search) else TopBarTitle(title) },
                navigationIcon = {
                    LiquidIconButton(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        stringResource(R.string.action_back),
                        onClick = { if (search.isOpen) search.close() else onBack() },
                    )
                },
                // En un álbum caben todas a la vista; en Me gusta, un género o una carpeta puede haber miles.
                actions = {
                    if (!search.isOpen && state.type != CollectionType.ALBUM && state.tracks.isNotEmpty()) SearchInListButton(search)
                },
            )
        },
    ) { padding ->
        if (state.loading) {
            SkeletonCollection(Modifier.padding(padding))
            return@Scaffold
        }
        if (search.isSearching) {
            FoundInList(
                state.tracks,
                search.query.orEmpty(),
                onPlay = { actions.play(state.tracks, it) },
                onMore = { index -> state.tracks.getOrNull(index)?.let { actions.openMenu(it) } },
                Modifier.padding(padding),
            )
            return@Scaffold
        }
        val isAlbum = state.type == CollectionType.ALBUM
        val haptics = LocalHapticFeedback.current
        // Copia local para que el arrastre se vea fluido; al soltar se guarda el orden en Room.
        var items by remember { mutableStateOf(state.tracks) }
        val listState = rememberLazyListState()
        val reorderState = rememberReorderableLazyListState(listState) { from, to ->
            val fromIndex = items.indexOfFirst { it.id.value == from.key }
            val toIndex = items.indexOfFirst { it.id.value == to.key }
            if (fromIndex >= 0 && toIndex >= 0) {
                items = items.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            }
        }
        // Lo que llega de la base mientras se arrastra (al sonar música se actualizan las canciones) no reemplaza el
        // orden a medio arrastre: la fila volvía de golpe a su lugar y se veía saltar hasta la portada.
        LaunchedEffect(state.tracks) { if (!reorderState.isAnyItemDragging) items = state.tracks }
        // Si al soltarla estaba topada arriba (el dedo sobre los botones), va de primera: ver StayBelowWhileDragging.
        val atTop = remember { booleanArrayOf(false) }
        fun commit(track: Track) {
            if (atTop[0] && listState.layoutInfo.visibleItemsInfo.any { it.key == "header" }) {
                items = items.sortedBy { if (it.id == track.id) 0 else 1 }
            }
            atTop[0] = false
            val index = items.indexOfFirst { it.id == track.id }
            if (index >= 0) viewModel.moveLiked(track, index)
        }
        val locked = LocalReorderLocked.current
        val moves = moveActions()
        var listTop by remember { mutableFloatStateOf(0f) }
        // La fila que se arrastra no pasa por encima de la portada ni del título (ni, sin ellos a la vista, de la lista).
        val minTop = {
            val header = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "header" }
            listTop + (header?.let { it.offset + it.size } ?: 0).coerceAtLeast(0)
        }
        Box(Modifier.fillMaxSize().padding(padding).onGloballyPositioned { listTop = it.positionInRoot().y }) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
            ) {
                item(key = "header") {
                    Header(
                        title = title,
                        subtitle = joinSubtitle(
                            state.subtitle?.let { if (isAlbum) artistOrUnknown(it) else it },
                            songCount(state.tracks.size),
                            songDuration(state.tracks.sumOf { it.durationMs }),
                        ),
                        artworkUri = state.artworkUri,
                        type = state.type,
                        coverKey = viewModel.coverKey,
                        onPlay = { actions.play(state.tracks) },
                        onShuffle = { actions.play(state.tracks, shuffle = true) },
                        enabled = state.tracks.isNotEmpty(),
                    )
                }
                if (state.type == CollectionType.ARTIST) {
                    val onlineSongs = albums.sumOf { it.onlineTracks.size }
                    val pendingInLibrary = state.tracks.count { it.isRemote && !it.downloaded }
                    if (onlineSongs + pendingInLibrary > 0 || downloadAll != DownloadAllState.Idle) {
                        item(key = "download_all") {
                            DownloadAllButton(
                                albumCount = albums.size,
                                songCount = onlineSongs + pendingInLibrary,
                                state = downloadAll,
                                onClick = viewModel::downloadAllAlbums,
                                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding).padding(bottom = 8.dp),
                            )
                        }
                    }
                    if (albums.isNotEmpty()) {
                        item(key = "albums_header") { SectionHeader(stringResource(R.string.library_albums)) }
                        // Cuadrícula de 3 columnas dentro de la misma lista (una cuadrícula perezosa anidada no se puede).
                        // itemsIndexed: en esta pantalla "items" es la copia local de las canciones.
                        itemsIndexed(albums.chunked(ALBUM_COLUMNS), key = { _, row -> "albums_${row.first().key}" }) { _, row ->
                            AlbumGridRow(
                                row = row,
                                onOpen = { album ->
                                    val id = album.albumId
                                    if (id != null) onOpenAlbum(id) else actions.playRemote(album.onlineTracks)
                                },
                            )
                        }
                        item(key = "songs_header") { SectionHeader(stringResource(R.string.library_songs)) }
                    }
                }
                itemsIndexed(items, key = { _, track -> track.id.value }) { index, track ->
                    if (!viewModel.reorderable) {
                        TrackRow(
                            track = track,
                            showArtwork = !isAlbum,
                            onClick = { actions.play(items, index) },
                            onMoreClick = { actions.openMenu(track) },
                        )
                        return@itemsIndexed
                    }
                    // "Me gusta": mantener pulsada la fila (o arrastrar el asa) la sube o la baja.
                    ReorderableItem(reorderState, key = track.id.value) { isDragging ->
                        StayBelowWhileDragging(isDragging, minTop, onLimit = { atTop[0] = it }) {
                            val elevation by animateDpAsState(if (isDragging) DRAG_ELEVATION else 0.dp, label = "drag")
                            Surface(
                                shadowElevation = elevation,
                                color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
                            ) {
                                val openMenu = {
                                    actions.openMenu(track, moves.forPosition(index, items.lastIndex) { viewModel.moveLiked(track, it) })
                                }
                                TrackRow(
                                    track = track,
                                    onClick = { actions.play(items, index) },
                                    onMoreClick = openMenu,
                                    // Con el orden bloqueado, mantenerla pulsada abre su menú en lugar de arrastrarla.
                                    onLongClick = if (locked) openMenu else null,
                                    modifier = Modifier.longPressDraggableHandle(
                                        enabled = !locked,
                                        onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                        onDragStopped = { commit(track) },
                                    ),
                                    trailing = if (locked) {
                                        null
                                    } else {
                                        {
                                            IconButton(
                                                onClick = {},
                                                modifier = Modifier.draggableHandle(
                                                    onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                                    onDragStopped = { commit(track) },
                                                ),
                                            ) {
                                                Icon(Icons.Rounded.DragHandle, stringResource(R.string.action_drag_handle))
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
            FastScrollbar(listState, Modifier.align(Alignment.CenterEnd).padding(bottom = LocalFloatingBarsPadding.current))
        }
    }
}

@Composable
private fun Header(
    title: String,
    subtitle: String,
    artworkUri: String?,
    type: CollectionType,
    coverKey: String?,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    enabled: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(Dimens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val shape = if (type == CollectionType.ARTIST) CircleShape else MaterialTheme.shapes.medium
        val size = Modifier.size(HEADER_ARTWORK)
        Artwork(
            model = artworkUri.takeIf { type != CollectionType.LIKED },
            contentDescription = null,
            modifier = coverKey?.let { size.travellingCover(it, listOfNotNull(artworkUri), shape, role = CoverRole.HEADER) } ?: size,
            shape = shape,
            placeholder = when (type) {
                CollectionType.LIKED -> Icons.Rounded.Favorite
                CollectionType.ARTIST -> Icons.Rounded.Person
                CollectionType.FOLDER -> Icons.Rounded.Folder
                else -> Icons.Rounded.MusicNote
            },
        )
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        PlayShuffleButtons(onPlay, onShuffle, enabled = enabled)
    }
}

/** Fila de la cuadrícula de álbumes del artista (3 por fila; la última puede quedar incompleta). */
@Composable
private fun AlbumGridRow(row: List<ArtistAlbum>, onOpen: (ArtistAlbum) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(ALBUM_GAP),
    ) {
        row.forEach { album ->
            Column(
                Modifier
                    .weight(1f)
                    .clip(MaterialTheme.shapes.medium.withTextBelow())
                    .clickable { onOpen(album) },
            ) {
                Box {
                    val square = Modifier.fillMaxWidth().aspectRatio(1f)
                    Artwork(
                        model = album.artworkUri,
                        contentDescription = null,
                        modifier = album.albumId?.let {
                            square.travellingCover(CoverKey.album(it), listOfNotNull(album.artworkUri), MaterialTheme.shapes.medium)
                        } ?: square,
                        shape = MaterialTheme.shapes.medium,
                        placeholder = Icons.Rounded.Album,
                    )
                    if (album.isOnline) {
                        Icon(
                            Icons.Rounded.Cloud,
                            contentDescription = stringResource(R.string.artist_album_online),
                            tint = Color.White,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                                .padding(3.dp)
                                .size(14.dp),
                        )
                    }
                }
                Text(
                    album.title,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    joinSubtitle(album.year?.toString(), songCount(album.trackCount)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
        // Huecos para que los álbumes de la última fila conserven el mismo ancho.
        repeat(ALBUM_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

/**
 * "Descargar todos los álbumes": distinto del botón de descarga de una canción. Lleva una pila de discos con la
 * flecha de descarga encima, un borde degradado y el conteo de álbumes y canciones, para que quede claro que baja
 * el catálogo completo del artista.
 */
@Composable
private fun DownloadAllButton(
    albumCount: Int,
    songCount: Int,
    state: DownloadAllState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    val busy = state == DownloadAllState.Preparing
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(colors.primaryContainer, colors.tertiaryContainer)))
            .border(1.5.dp, Brush.horizontalGradient(listOf(colors.primary, colors.tertiary)), shape)
            .clickable(enabled = !busy && state !is DownloadAllState.Queued, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.LibraryMusic, contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(34.dp))
            Icon(
                Icons.Rounded.Download,
                contentDescription = null,
                tint = colors.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .background(colors.primary, CircleShape)
                    .padding(2.dp)
                    .size(16.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.artist_download_all),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onPrimaryContainer,
            )
            Text(
                when (state) {
                    DownloadAllState.Preparing -> stringResource(R.string.artist_download_all_preparing)
                    is DownloadAllState.Queued -> pluralStringResource(R.plurals.artist_download_all_queued, state.count, state.count)
                    DownloadAllState.NothingToDo -> stringResource(R.string.artist_download_all_done)
                    DownloadAllState.Idle -> stringResource(R.string.artist_download_all_desc, albumCount, songCount)
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onPrimaryContainer.copy(alpha = 0.8f),
            )
        }
        when {
            busy -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)

            state is DownloadAllState.Queued || state == DownloadAllState.NothingToDo ->
                Icon(Icons.Rounded.DownloadDone, contentDescription = null, tint = colors.primary)

            else -> Icon(Icons.Rounded.KeyboardDoubleArrowDown, contentDescription = null, tint = colors.primary)
        }
    }
}

private const val ALBUM_COLUMNS = 3
private val ALBUM_GAP = 12.dp

private val HEADER_ARTWORK = 200.dp

/** Sombra de la fila mientras se arrastra en "Me gusta". */
private val DRAG_ELEVATION = 8.dp
