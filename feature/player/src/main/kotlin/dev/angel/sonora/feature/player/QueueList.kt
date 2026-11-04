package dev.angel.sonora.feature.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.QueueItem
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalReorderLocked
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.MenuAction
import dev.angel.sonora.core.ui.actions.moveActions
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.theme.Dimens
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * "A continuación": ver la cola, reordenar arrastrando y quitar deslizando. Va dentro de [QueuePanel]; con
 * [nestedScroll] la lista le pasa al panel lo que no usa (bajar estando ya en la primera canción lo cierra).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueList(
    state: PlaybackState,
    onPlay: (Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onRemove: (Int) -> Unit,
    /** Con Automix: ordena lo que viene para que las mezclas encajen (tonalidad y tempo). */
    onOrderForMix: (() -> Unit)? = null,
    nestedScroll: NestedScrollConnection? = null,
) {
    val haptics = LocalHapticFeedback.current
    var items by remember { mutableStateOf(state.queue) }
    LaunchedEffect(state.queue) { items = state.queue }
    var dragStart by remember { mutableIntStateOf(-1) }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.currentIndex.coerceAtLeast(0))
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = items.indexOfFirst { it.key == from.key }
        val toIndex = items.indexOfFirst { it.key == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            items = items.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }
    val moveUp = stringResource(R.string.action_move_up)
    val moveDown = stringResource(R.string.action_move_down)
    val locked = LocalReorderLocked.current
    val moves = moveActions()
    val playNextLabel = stringResource(R.string.action_play_next)
    val removeLabel = stringResource(R.string.player_queue_remove)

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.player_up_next),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            if (onOrderForMix != null && items.size > 2) {
                TextButton(onClick = onOrderForMix) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text(stringResource(R.string.queue_order_for_mix))
                }
            }
        }
        // Mix del recomendador: la cola se alarga sola. Como no se puede bajar algo infinito, se descargan las próximas 50.
        if (state.current?.recommended == true) {
            val actions = LocalTrackActions.current
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.AllInclusive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(
                    stringResource(R.string.mix_infinite),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = actions::downloadUpNext) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text(stringResource(R.string.mix_download_next))
                }
            }
        }
        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.player_queue_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
            return@Column
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(if (nestedScroll != null) Modifier.nestedScroll(nestedScroll) else Modifier),
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
        ) {
            itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                ReorderableItem(reorderState, key = item.key) { isDragging ->
                    val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp, label = "drag")
                    val dismissState = rememberSwipeToDismissBoxState()
                    LaunchedEffect(dismissState.currentValue) {
                        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                            // Primero se quita y luego se devuelve la fila a su lugar (el orden importa: ver PlaylistDetailScreen).
                            state.queue.indexOfFirst { it.key == item.key }.takeIf { it >= 0 }?.let(onRemove)
                            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                        }
                    }
                    SwipeToDismissBox(
                        state = dismissState,
                        enableDismissFromStartToEnd = false,
                        // La canción que suena no se puede quitar deslizando.
                        gesturesEnabled = index != state.currentIndex,
                        backgroundContent = {
                            if (dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                                Box(
                                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(24.dp, 0.dp),
                                    contentAlignment = Alignment.CenterEnd,
                                ) {
                                    Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        },
                    ) {
                        Surface(
                            shadowElevation = elevation,
                            // Opaco: el fondo rojo de "quitar" solo debe verse al deslizar.
                            color = if (isDragging) {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                        ) {
                            // Con el orden bloqueado: un menú para mover la canción a propósito (sin arrastrar).
                            var menuOpen by remember { mutableStateOf(false) }
                            val current = state.currentIndex
                            // "Reproducir siguiente": justo después de la que suena (quitarla de antes corre una posición).
                            val nextTarget = if (index < current) current else current + 1
                            val menu: List<MenuAction> = buildList {
                                if (index != current && nextTarget != index) {
                                    add(MenuAction(playNextLabel, Icons.Rounded.QueuePlayNext) { onMove(index, nextTarget) })
                                }
                                addAll(moves.forPosition(index, items.lastIndex) { onMove(index, it) })
                                if (index != current) add(MenuAction(removeLabel, Icons.Rounded.RemoveCircleOutline) { onRemove(index) })
                            }
                            QueueRow(
                                item = item,
                                isCurrent = item.key == state.current?.key,
                                onClick = { state.queue.indexOfFirst { it.key == item.key }.takeIf { it >= 0 }?.let(onPlay) },
                                onLongClick = if (locked) ({ menuOpen = true }) else null,
                                // Mantener pulsada la fila también la mueve (no solo el asa).
                                modifier = Modifier.longPressDraggableHandle(
                                    enabled = !locked,
                                    onDragStarted = {
                                        dragStart = items.indexOfFirst { it.key == item.key }
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragStopped = {
                                        val end = items.indexOfFirst { it.key == item.key }
                                        if (dragStart >= 0 && end >= 0 && dragStart != end) onMove(dragStart, end)
                                        dragStart = -1
                                    },
                                ).semantics {
                                    customActions = listOfNotNull(
                                        CustomAccessibilityAction(moveUp) {
                                            onMove(index, index - 1)
                                            true
                                        }.takeIf { index > 0 },
                                        CustomAccessibilityAction(moveDown) {
                                            onMove(index, index + 1)
                                            true
                                        }
                                            .takeIf { index < items.lastIndex },
                                    )
                                },
                                handle = {
                                    if (locked) {
                                        Box {
                                            IconButton(onClick = { menuOpen = true }) {
                                                Icon(Icons.Rounded.MoreVert, stringResource(R.string.action_more))
                                            }
                                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                                menu.forEach { action ->
                                                    DropdownMenuItem(
                                                        text = { Text(action.label) },
                                                        leadingIcon = { Icon(action.icon, contentDescription = null) },
                                                        onClick = {
                                                            menuOpen = false
                                                            action.onClick()
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                        return@QueueRow
                                    }
                                    IconButton(
                                        onClick = {},
                                        modifier = Modifier.draggableHandle(
                                            onDragStarted = {
                                                dragStart = items.indexOfFirst { it.key == item.key }
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDragStopped = {
                                                val end = items.indexOfFirst { it.key == item.key }
                                                if (dragStart >= 0 && end >= 0 && dragStart != end) onMove(dragStart, end)
                                                dragStart = -1
                                            },
                                        ),
                                    ) {
                                        Icon(Icons.Rounded.DragHandle, stringResource(R.string.action_drag_handle))
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueRow(
    item: QueueItem,
    isCurrent: Boolean,
    onClick: () -> Unit,
    handle: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = Dimens.ScreenPadding, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(item.artworkUri, null, Modifier.size(Dimens.RowArtwork))
        Spacer(Modifier.width(Dimens.ItemSpacing))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = joinSubtitle(artistOrUnknown(item.artist), formatDuration(item.durationMs)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        handle()
    }
}
