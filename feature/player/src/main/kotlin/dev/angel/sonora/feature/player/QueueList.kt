package dev.angel.sonora.feature.player

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.QueueItem
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalReorderLocked
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.MenuAction
import dev.angel.sonora.core.ui.actions.moveActions
import dev.angel.sonora.core.ui.component.ArtistLink
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.format.songDuration
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.player.R as PlayerR
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * "A continuación" dentro de [QueuePanel] (sube desde abajo siguiendo al dedo): de dónde viene la cola, Guardar lo de
 * internet en una lista, el mix infinito, los filtros Todo / Música popular / Por descubrir y la lista. Con
 * [nestedScroll] la lista le pasa al panel lo que no usa (bajar estando ya en la primera canción lo cierra).
 */
@Composable
internal fun QueueList(
    state: PlaybackState,
    onPlay: (Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onRemove: (Int) -> Unit,
    /** Con Automix: ordena lo que viene para que las mezclas encajen (tonalidad y tempo). */
    onOrderForMix: (() -> Unit)? = null,
    nestedScroll: NestedScrollConnection? = null,
    queue: QueueViewModel = hiltViewModel(),
) {
    val tracks by queue.tracks.collectAsStateWithLifecycle()
    val filter by queue.filter.collectAsStateWithLifecycle()
    val visible by queue.visible.collectAsStateWithLifecycle()
    val actions = LocalTrackActions.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            QueueHeading(state.queueTitle, Modifier.weight(1f).padding(vertical = 4.dp))
            // "Guardar" pone la cola en una lista sin descargar. Ya no hay "Descargar todo": tocado junto a una canción
            // parecía bajar esa y bajaba la cola entera (todos los resultados de una búsqueda). Cada canción se baja
            // con su botón en el reproductor o desde su menú.
            OutlinedButton(onClick = { actions.saveToPlaylist(tracks.tracks) }, enabled = tracks.tracks.isNotEmpty()) {
                Icon(Icons.Rounded.PlaylistAdd, null, Modifier.size(18.dp))
                Text(stringResource(PlayerR.string.player_queue_save), Modifier.padding(start = 6.dp))
            }
        }
        if (onOrderForMix != null && state.queue.size > 2) {
            TextButton(onClick = onOrderForMix, modifier = Modifier.padding(start = 12.dp)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                Text(stringResource(PlayerR.string.queue_order_for_mix))
            }
        }
        InfiniteMixRow(state, Modifier.padding(start = 24.dp, end = 12.dp, bottom = 4.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QueueFilter.entries.forEach { option ->
                FilterChip(selected = filter == option, onClick = {
                    queue.setFilter(option)
                }, label = { Text(stringResource(option.label)) })
            }
        }
        if (filter != QueueFilter.ALL) {
            val list by remember(filter) { queue.suggestions(filter) }.collectAsStateWithLifecycle()
            DiscoverRows(
                list = list,
                hint = if (filter ==
                    QueueFilter.KNOWN
                ) {
                    PlayerR.string.player_queue_known_hint
                } else {
                    PlayerR.string.player_queue_discover_hint
                },
                onPlay = queue::playDiscovered,
                onLoadMore = { queue.loadMore(filter) },
                nestedScroll = nestedScroll,
            )
        } else {
            QueueRows(
                state = state,
                onPlay = onPlay,
                onMove = onMove,
                onRemove = onRemove,
                rowColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                visible = visible,
                nestedScroll = nestedScroll,
            )
        }
    }
}

/**
 * "Música popular" y "Música por descubrir": en línea y del mismo género que la cola. Al acercarse al final se pide la siguiente página;
 * tocar una la pone a sonar ya, sin quitar la lista que se estaba escuchando. "+" la agrega al final de la cola.
 */
@Composable
private fun DiscoverRows(
    list: DiscoverList,
    @StringRes hint: Int,
    onPlay: (Track) -> Unit,
    onLoadMore: () -> Unit,
    nestedScroll: NestedScrollConnection?,
) {
    val actions = LocalTrackActions.current
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - LOAD_MORE_AHEAD
        }
    }
    LaunchedEffect(nearEnd, list.tracks.size) { if (nearEnd) onLoadMore() }
    if (list.tracks.isEmpty() && !list.loading) {
        Text(
            text = stringResource(PlayerR.string.player_queue_discover_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp),
        )
        return
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().let { if (nestedScroll != null) it.nestedScroll(nestedScroll) else it },
    ) {
        item(key = "hint") {
            Text(
                text = stringResource(hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )
        }
        items(list.tracks, key = { it.id.value }) { track ->
            TrackRow(
                track = track,
                onClick = { onPlay(track) },
                trailing = {
                    IconButton(onClick = { actions.addToQueue(listOf(track)) }) {
                        Icon(Icons.Rounded.Add, stringResource(R.string.action_add_to_queue))
                    }
                },
            )
        }
        if (list.loading) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
        }
    }
}

/** Cuántas filas antes del final se pide la siguiente página. */
private const val LOAD_MORE_AHEAD = 4

private val QueueFilter.label: Int
    get() = when (this) {
        QueueFilter.ALL -> PlayerR.string.player_queue_all
        QueueFilter.KNOWN -> PlayerR.string.player_queue_known
        QueueFilter.DISCOVER -> PlayerR.string.player_queue_discover
    }

/** Mix del recomendador: la cola se alarga sola. Como no se puede bajar algo infinito, se descargan las próximas 50. */
@Composable
internal fun InfiniteMixRow(state: PlaybackState, modifier: Modifier = Modifier) {
    if (state.current?.recommended != true) return
    val actions = LocalTrackActions.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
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
        TextButton(onClick = { actions.downloadMix() }) {
            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
            Text(stringResource(R.string.mix_download_next))
        }
    }
}

/** Las filas de la cola: reordenar arrastrando, quitar deslizando y menú con el orden bloqueado. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueRows(
    state: PlaybackState,
    onPlay: (Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onRemove: (Int) -> Unit,
    rowColor: Color,
    modifier: Modifier = Modifier,
    /** Solo estas canciones (filtro "Música popular" / "Por descubrir"); null muestra todas. */
    visible: Set<TrackId>? = null,
    nestedScroll: NestedScrollConnection? = null,
) {
    val haptics = LocalHapticFeedback.current
    var items by remember { mutableStateOf(state.queue) }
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
    // Lo que llega de la base mientras se arrastra (al sonar música se actualizan las canciones) no reemplaza el
    // orden a medio arrastre: la fila volvía de golpe a su lugar y se veía saltar hasta la portada.
    LaunchedEffect(state.queue) { if (!reorderState.isAnyItemDragging) items = state.queue }
    val moveUp = stringResource(R.string.action_move_up)
    val moveDown = stringResource(R.string.action_move_down)
    // Con un filtro no se reordena arrastrando: el menú sigue moviendo dentro de la cola completa.
    val locked = LocalReorderLocked.current || visible != null
    val moves = moveActions()
    val playNextLabel = stringResource(R.string.action_play_next)
    val removeLabel = stringResource(PlayerR.string.player_queue_remove)

    val shown = if (visible == null) items else items.filter { it.trackId in visible }

    if (shown.isEmpty()) {
        Text(
            text = stringResource(if (visible == null) PlayerR.string.player_queue_empty else PlayerR.string.player_queue_filter_empty),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp),
        )
        return
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().then(if (nestedScroll != null) Modifier.nestedScroll(nestedScroll) else Modifier),
        contentPadding = WindowInsets.navigationBars.asPaddingValues(),
    ) {
        itemsIndexed(shown, key = { _, item -> item.key }) { _, item ->
            // La posición real en la cola (con un filtro, la fila visible no coincide).
            val index = items.indexOfFirst { it.key == item.key }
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
                val playing = index == state.currentIndex
                SwipeToDismissBox(
                    state = dismissState,
                    modifier = if (playing) Modifier.ignoreSideSwipes() else Modifier,
                    enableDismissFromStartToEnd = false,
                    // La canción que suena no se puede quitar deslizando.
                    gesturesEnabled = !playing,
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
                        color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHighest else rowColor,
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

/** Deslizar de lado no hace nada. Sin esto contaba como un toque: la canción que suena volvía a empezar. */
private fun Modifier.ignoreSideSwipes(): Modifier = pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume() } }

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
            Row {
                // Solo el nombre se toca (abre al artista); el resto de la fila salta a esa canción.
                ArtistLink(
                    artist = item.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false),
                    enabled = item.artistLinkable,
                )
                songDuration(item.durationMs)?.let {
                    Text(
                        " · $it",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        handle()
    }
}
