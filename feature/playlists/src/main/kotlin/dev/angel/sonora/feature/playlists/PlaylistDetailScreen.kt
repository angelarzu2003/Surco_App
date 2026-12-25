package dev.angel.sonora.feature.playlists

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistEntry
import dev.angel.sonora.core.domain.model.PlaylistFormat
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.LocalReorderLocked
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.MenuAction
import dev.angel.sonora.core.ui.actions.launchOrTell
import dev.angel.sonora.core.ui.actions.moveActions
import dev.angel.sonora.core.ui.actions.rememberSafeScope
import dev.angel.sonora.core.ui.component.CollageArtwork
import dev.angel.sonora.core.ui.component.FastScrollbar
import dev.angel.sonora.core.ui.component.FoundInList
import dev.angel.sonora.core.ui.component.PlayShuffleButtons
import dev.angel.sonora.core.ui.component.PlaylistDialog
import dev.angel.sonora.core.ui.component.SearchInListButton
import dev.angel.sonora.core.ui.component.SearchInListField
import dev.angel.sonora.core.ui.component.SkeletonCollection
import dev.angel.sonora.core.ui.component.StayBelowWhileDragging
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.component.rememberSearchInList
import dev.angel.sonora.core.ui.flight.CoverKey
import dev.angel.sonora.core.ui.flight.CoverRole
import dev.angel.sonora.core.ui.flight.travellingCover
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.format.songDuration
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.share.rememberSharePlaylist
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.playlists.R as PlaylistsR
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailRoute(onBack: () -> Unit, viewModel: PlaylistDetailViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canSuggest by viewModel.canSuggest.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val messenger = LocalMessenger.current
    val actions = LocalTrackActions.current
    val scope = rememberSafeScope()
    var editing by rememberSaveable { mutableStateOf(false) }
    val search = rememberSearchInList()

    val removedText = stringResource(PlaylistsR.string.playlist_entry_removed)
    val undoLabel = stringResource(PlaylistsR.string.action_undo)
    val removeLabel = stringResource(PlaylistsR.string.action_remove_from_playlist)

    // Si la lista se borra desde otro lado, se cierra la pantalla.
    LaunchedEffect(state.loading, state.playlist) {
        if (!state.loading && state.playlist == null) onBack()
    }

    fun removeEntry(entry: PlaylistEntry) {
        scope.launch {
            val removed = viewModel.remove(entry.entryId) ?: return@launch
            messenger.show(removedText.format(removed.track.title), undoLabel, viewModel.undoRemove(removed))
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { if (search.isOpen) SearchInListField(search) else TopBarTitle(state.playlist?.name.orEmpty()) },
                navigationIcon = {
                    LiquidIconButton(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        stringResource(R.string.action_back),
                        onClick = { if (search.isOpen) search.close() else onBack() },
                    )
                },
                actions = {
                    if (search.isOpen) return@SonoraTopBar
                    if (state.entries.isNotEmpty()) SearchInListButton(search)
                    // La lista con un enlace por canción: otro Surco la importa entera y cualquiera puede abrir las canciones.
                    val sharePlaylist = rememberSharePlaylist()
                    if (state.entries.isNotEmpty()) {
                        LiquidIconButton(Icons.Rounded.Share, stringResource(R.string.share_playlist), onClick = {
                            sharePlaylist(state.playlist?.name.orEmpty(), state.entries.map { it.track })
                        })
                    }
                    LiquidIconButton(Icons.Rounded.Edit, stringResource(PlaylistsR.string.action_edit), onClick = { editing = true })
                    PlaylistMenu(state, canSuggest, viewModel, onBack)
                },
            )
        },
    ) { padding ->
        val playlist = state.playlist
        if (state.loading || playlist == null) {
            SkeletonCollection(Modifier.padding(padding))
            return@Scaffold
        }
        val playFrom = { index: Int -> actions.play(state.entries.map { it.track }, index, from = playlist.name) }
        if (search.isSearching) {
            val tracks = remember(state.entries) { state.entries.map { it.track } }
            FoundInList(
                tracks,
                search.query.orEmpty(),
                onPlay = playFrom,
                onMore = { index ->
                    val entry = state.entries.getOrNull(index)
                    if (entry != null) {
                        actions.openMenu(
                            entry.track,
                            listOf(MenuAction(removeLabel, Icons.Rounded.RemoveCircleOutline) { removeEntry(entry) }),
                        )
                    }
                },
                Modifier.padding(padding),
            )
            return@Scaffold
        }
        ReorderableEntries(
            playlist = playlist,
            entries = state.entries,
            onMove = viewModel::move,
            onRemove = ::removeEntry,
            onPlay = playFrom,
            onShuffle = { actions.play(state.entries.map { it.track }, shuffle = true, from = playlist.name) },
            modifier = Modifier.padding(padding),
        )
    }

    suggestions?.let { current ->
        PlaylistSuggestionsSheet(current, onAdd = viewModel::addSuggestions, onDismiss = viewModel::closeSuggestions)
    }

    val playlist = state.playlist
    if (editing && playlist != null) {
        PlaylistDialog(
            title = stringResource(PlaylistsR.string.playlist_edit),
            confirmLabel = stringResource(R.string.action_save),
            initialName = playlist.name,
            initialDescription = playlist.description,
            onConfirm = { name, description ->
                editing = false
                viewModel.update(name, description)
            },
            onDismiss = { editing = false },
        )
    }
}

/** El menú ⋮ de la lista. Lo que tarda o puede fallar lo hace [PlaylistWork]. */
@Composable
private fun PlaylistMenu(state: PlaylistDetailUiState, canSuggest: Boolean, viewModel: PlaylistDetailViewModel, onBack: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun choose(action: () -> Unit) {
        open = false
        action()
    }

    val messenger = LocalMessenger.current
    val resources = LocalResources.current
    val scope = rememberSafeScope()
    val context = LocalContext.current
    val work = remember(viewModel, messenger, resources) { PlaylistWork(viewModel, messenger, resources, scope) }
    // Un selector por formato: el tipo del archivo se fija al crear el contrato.
    val exportM3u = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PlaylistFormat.M3U.mimeType)) {
        work.export(PlaylistFormat.M3U, it)
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PlaylistFormat.CSV.mimeType)) {
        work.export(PlaylistFormat.CSV, it)
    }
    // Selector de fotos del sistema: no necesita permiso de almacenamiento.
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), work::changeCover)

    Box {
        LiquidIconButton(Icons.Rounded.MoreVert, stringResource(R.string.action_more), onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Borrar va primero (en rojo y con "Deshacer"): no hay que buscarlo hasta abajo.
            DropdownMenuItem(
                text = {
                    Text(stringResource(PlaylistsR.string.action_delete_playlist), color = MaterialTheme.colorScheme.error)
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                onClick = { choose { work.delete(onBack) } },
            )
            HorizontalDivider()
            // Importada de YouTube Music o Spotify: se puede traer lo que le agregaron allá.
            if (state.playlist?.sourceUrl != null) {
                MenuEntry(stringResource(PlaylistsR.string.playlist_refresh), Icons.Rounded.Sync) { choose(work::refresh) }
            }
            // Con la IA de recomendaciones (mejora 5.3): canciones que encajan con la lista.
            if (canSuggest && state.entries.isNotEmpty()) {
                MenuEntry(stringResource(PlaylistsR.string.playlist_suggest), Icons.Rounded.AutoAwesome) { choose(viewModel::suggest) }
            }
            MenuEntry(stringResource(PlaylistsR.string.playlist_remove_duplicates), Icons.Rounded.ContentCopy) {
                choose(work::removeDuplicates)
            }
            MenuEntry(stringResource(PlaylistsR.string.playlist_change_cover), Icons.Rounded.Image) {
                choose { pickCover.launchOrTell(context, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            }
            if (state.playlist?.coverUri != null) {
                MenuEntry(stringResource(PlaylistsR.string.playlist_remove_cover), Icons.Rounded.HideImage) {
                    choose(viewModel::removeCover)
                }
            }
            listOf(PlaylistFormat.M3U to exportM3u, PlaylistFormat.CSV to exportCsv).forEach { (format, launcher) ->
                MenuEntry(stringResource(PlaylistsR.string.playlist_export, format.name), Icons.Rounded.IosShare) {
                    choose { launcher.launchOrTell(context, "${state.playlist?.name ?: "lista"}.${format.extension}") }
                }
            }
        }
    }
}

@Composable
private fun MenuEntry(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        onClick = onClick,
    )
}

@Composable
private fun ReorderableEntries(
    playlist: Playlist,
    entries: List<PlaylistEntry>,
    onMove: (entryId: Long, toIndex: Int) -> Unit,
    onRemove: (PlaylistEntry) -> Unit,
    onPlay: (Int) -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actions = LocalTrackActions.current
    val haptics = LocalHapticFeedback.current
    val removeLabel = stringResource(PlaylistsR.string.action_remove_from_playlist)
    val moveUpLabel = stringResource(R.string.action_move_up)
    val moveDownLabel = stringResource(R.string.action_move_down)
    val locked = LocalReorderLocked.current
    val moves = moveActions()

    // Copia local para que el arrastre se vea fluido; al soltar se guarda una sola posición en Room.
    var items by remember { mutableStateOf(entries) }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = items.indexOfFirst { it.entryId == from.key }
        val toIndex = items.indexOfFirst { it.entryId == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            items = items.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }
    // Lo que llega de la base mientras se arrastra (al sonar música se actualizan las canciones) no reemplaza el
    // orden a medio arrastre: la fila volvía de golpe a su lugar y se veía saltar hasta la portada.
    LaunchedEffect(entries) { if (!reorderState.isAnyItemDragging) items = entries }

    // Si al soltarla estaba topada arriba (el dedo sobre los botones), va de primera: ver StayBelowWhileDragging.
    val atTop = remember { booleanArrayOf(false) }

    fun commit(entryId: Long) {
        if (atTop[0] && listState.layoutInfo.visibleItemsInfo.any { it.key == "header" }) {
            items = items.sortedBy { if (it.entryId == entryId) 0 else 1 }
        }
        atTop[0] = false
        val index = items.indexOfFirst { it.entryId == entryId }
        if (index >= 0) onMove(entryId, index)
    }

    var listTop by remember { mutableFloatStateOf(0f) }
    // La fila que se arrastra no pasa por encima de la portada ni del título (ni, sin ellos a la vista, de la lista).
    val minTop = {
        val header = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "header" }
        listTop + (header?.let { it.offset + it.size } ?: 0).coerceAtLeast(0)
    }
    Box(modifier.fillMaxSize().onGloballyPositioned { listTop = it.positionInRoot().y }) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item(key = "header") {
                PlaylistHeader(playlist, entries, onPlay = { onPlay(0) }, onShuffle = onShuffle)
            }
            if (items.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(PlaylistsR.string.playlist_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                }
            }
            itemsIndexed(items, key = { _, entry -> entry.entryId }) { index, entry ->
                ReorderableItem(reorderState, key = entry.entryId) { isDragging ->
                    StayBelowWhileDragging(isDragging, minTop, onLimit = { atTop[0] = it }) {
                        val elevation by animateDpAsState(if (isDragging) DRAG_ELEVATION else 0.dp, label = "drag")
                        val dismissState = rememberSwipeToDismissBoxState()
                        LaunchedEffect(dismissState.currentValue) {
                            if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                                // Primero se pide quitarla (no suspende); luego se devuelve la fila a su lugar.
                                // La lista guarda el estado de cada fila por su clave: si quedara "deslizada",
                                // al deshacer la fila volvería con ese estado y se quitaría otra vez.
                                // (Al revés no funciona: devolverla reinicia este efecto y cancela la quita.)
                                onRemove(entry)
                                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                            }
                        }
                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            // Solo mientras se desliza: en reposo la fila es transparente y deja ver el fondo de vidrio.
                            backgroundContent = {
                                if (dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart) DismissBackground()
                            },
                        ) {
                            Surface(
                                shadowElevation = elevation,
                                // Al arrastrar se levanta con fondo propio; en reposo es transparente.
                                color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
                            ) {
                                // Menú ⋮: también para mover la canción (así se cambia el orden con el arrastre bloqueado).
                                val openMenu = {
                                    actions.openMenu(
                                        entry.track,
                                        moves.forPosition(index, items.lastIndex) { onMove(entry.entryId, it) } +
                                            MenuAction(removeLabel, Icons.Rounded.RemoveCircleOutline) { onRemove(entry) },
                                    )
                                }
                                TrackRow(
                                    track = entry.track,
                                    onClick = { onPlay(index) },
                                    onMoreClick = openMenu,
                                    // Con el orden bloqueado, mantenerla pulsada abre su menú en lugar de arrastrarla.
                                    onLongClick = if (locked) openMenu else null,
                                    modifier = Modifier
                                        .longPressDraggableHandle(
                                            enabled = !locked,
                                            onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                            onDragStopped = { commit(entry.entryId) },
                                        )
                                        .semantics {
                                            // Alternativa accesible al arrastre (TalkBack).
                                            customActions = listOfNotNull(
                                                CustomAccessibilityAction(moveUpLabel) {
                                                    onMove(entry.entryId, index - 1)
                                                    true
                                                }.takeIf { index > 0 },
                                                CustomAccessibilityAction(moveDownLabel) {
                                                    onMove(entry.entryId, index + 1)
                                                    true
                                                }.takeIf { index < items.lastIndex },
                                                CustomAccessibilityAction(removeLabel) {
                                                    onRemove(entry)
                                                    true
                                                },
                                            )
                                        },
                                    trailing = if (locked) {
                                        null
                                    } else {
                                        {
                                            IconButton(
                                                onClick = {},
                                                modifier = Modifier.draggableHandle(
                                                    onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                                    onDragStopped = { commit(entry.entryId) },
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
        FastScrollbar(listState, Modifier.align(Alignment.CenterEnd).padding(bottom = LocalFloatingBarsPadding.current))
    }
}

@Composable
private fun DismissBackground() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Icon(
            Icons.Rounded.Delete,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun PlaylistHeader(playlist: Playlist, entries: List<PlaylistEntry>, onPlay: () -> Unit, onShuffle: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(Dimens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CollageArtwork(
            models = playlist.artwork,
            contentDescription = null,
            modifier = Modifier
                .size(HEADER_ARTWORK)
                .travellingCover(
                    CoverKey.playlist(playlist.id.value),
                    playlist.artwork,
                    MaterialTheme.shapes.medium,
                    role = CoverRole.HEADER,
                ),
            shape = MaterialTheme.shapes.medium,
        )
        Spacer(Modifier.height(16.dp))
        Text(playlist.name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (playlist.description.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = playlist.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = joinSubtitle(songCount(entries.size), songDuration(entries.sumOf { it.track.durationMs })),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        PlayShuffleButtons(onPlay, onShuffle, enabled = entries.isNotEmpty())
    }
}

private val HEADER_ARTWORK = 200.dp
private val DRAG_ELEVATION = 8.dp
