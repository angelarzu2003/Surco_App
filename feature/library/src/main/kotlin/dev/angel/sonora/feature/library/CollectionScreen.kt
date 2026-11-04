package dev.angel.sonora.feature.library

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SecondaryButton
import dev.angel.sonora.core.ui.component.SkeletonCollection
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.library.R as LibraryR
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionRoute(onBack: () -> Unit, viewModel: CollectionViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val title = state.title ?: when (state.type) {
        CollectionType.LIKED -> stringResource(LibraryR.string.library_liked_songs)
        CollectionType.ARTIST -> stringResource(R.string.unknown_artist)
        else -> stringResource(R.string.unknown_album)
    }
    val actions = LocalTrackActions.current

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        if (state.loading) {
            SkeletonCollection(Modifier.padding(padding))
            return@Scaffold
        }
        val isAlbum = state.type == CollectionType.ALBUM
        val haptics = LocalHapticFeedback.current
        // Copia local para que el arrastre se vea fluido; al soltar se guarda el orden en Room.
        var items by remember { mutableStateOf(state.tracks) }
        LaunchedEffect(state.tracks) { items = state.tracks }
        val listState = rememberLazyListState()
        val reorderState = rememberReorderableLazyListState(listState) { from, to ->
            val fromIndex = items.indexOfFirst { it.id.value == from.key }
            val toIndex = items.indexOfFirst { it.id.value == to.key }
            if (fromIndex >= 0 && toIndex >= 0) {
                items = items.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            }
        }
        fun commit(track: Track) {
            val index = items.indexOfFirst { it.id == track.id }
            if (index >= 0) viewModel.moveLiked(track, index)
        }
        val locked = LocalReorderLocked.current
        val moves = moveActions()
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            state = listState,
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item(key = "header") {
                Header(
                    title = title,
                    subtitle = joinSubtitle(
                        state.subtitle?.let { if (isAlbum) artistOrUnknown(it) else it },
                        songCount(state.tracks.size),
                        formatDuration(state.tracks.sumOf { it.durationMs }),
                    ),
                    artworkUri = state.artworkUri,
                    type = state.type,
                    onPlay = { actions.play(state.tracks) },
                    onShuffle = { actions.play(state.tracks, shuffle = true) },
                    enabled = state.tracks.isNotEmpty(),
                )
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
}

@Composable
private fun Header(
    title: String,
    subtitle: String,
    artworkUri: String?,
    type: CollectionType,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    enabled: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(Dimens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(
            model = artworkUri.takeIf { type != CollectionType.LIKED },
            contentDescription = null,
            modifier = Modifier.size(HEADER_ARTWORK),
            shape = if (type == CollectionType.ARTIST) CircleShape else MaterialTheme.shapes.medium,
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
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryButton(onClick = onPlay, enabled = enabled) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Text(stringResource(R.string.action_play), modifier = Modifier.padding(start = 8.dp))
            }
            SecondaryButton(onClick = onShuffle, enabled = enabled) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null)
                Text(stringResource(R.string.action_shuffle), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

private val HEADER_ARTWORK = 200.dp

/** Sombra de la fila mientras se arrastra en "Me gusta". */
private val DRAG_ELEVATION = 8.dp
