package dev.angel.sonora.feature.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSort
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.launchOrTell
import dev.angel.sonora.core.ui.actions.rememberSafeScope
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.CollageArtwork
import dev.angel.sonora.core.ui.component.CollectionRow
import dev.angel.sonora.core.ui.component.FastScrollbar
import dev.angel.sonora.core.ui.component.MediaCard
import dev.angel.sonora.core.ui.component.PlaylistDialog
import dev.angel.sonora.core.ui.component.SelectedCount
import dev.angel.sonora.core.ui.component.SkeletonTrackList
import dev.angel.sonora.core.ui.component.SkeletonTrackRow
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.flight.CoverKey
import dev.angel.sonora.core.ui.flight.travellingCover
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.playlistSubtitle
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.glass.GlassChip
import dev.angel.sonora.core.ui.glass.GlassChipGroup
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TAB_CONTENT_MS
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.glass.tabContentTransform
import dev.angel.sonora.core.ui.navigation.fadeWithoutLayer
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.library.R as LibraryR
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun LibraryRoute(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    onOpenCollection: (CollectionType, String?) -> Unit,
    onImportLink: () -> Unit,
    onImportFile: (String) -> Unit,
    onChooseFolders: () -> Unit = {},
    downloads: @Composable () -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val grid by viewModel.gridView.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    val scope = rememberSafeScope()
    // Selector de documentos: la app solo recibe permiso para el archivo elegido.
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onImportFile(it.toString()) }
    }

    val context = LocalContext.current
    BackHandler(enabled = selection.isNotEmpty()) { viewModel.clearSelection() }
    val playlistSelection by viewModel.playlistPicker.selection.collectAsStateWithLifecycle()
    BackHandler(enabled = playlistSelection.isNotEmpty()) { viewModel.playlistPicker.clear() }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    if (confirmDelete) {
        DeletePlaylistsDialog(playlistSelection.size, viewModel.playlistPicker, scope, onDismiss = { confirmDelete = false })
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            if (playlistSelection.isNotEmpty()) {
                PlaylistSelectionTopBar(
                    count = playlistSelection.size,
                    onClear = viewModel.playlistPicker::clear,
                    onSelectAll = viewModel.playlistPicker::selectAll,
                    onDelete = { confirmDelete = true },
                )
            } else if (selection.isNotEmpty()) {
                val songs by viewModel.songs.collectAsStateWithLifecycle()
                SelectionTopBar(
                    selected = songs.orEmpty().filter { it.id in selection },
                    onClear = viewModel::clearSelection,
                )
            } else {
                LibraryTopBar(
                    grid = grid,
                    showGridToggle = tab != LibraryTab.SONGS && tab != LibraryTab.DOWNLOADS,
                    onToggleGrid = viewModel::toggleGrid,
                    onOpenSearch = onOpenSearch,
                    onOpenSettings = onOpenSettings,
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            TabChips(selected = tab, onSelect = viewModel::selectTab)
            // El contenido sigue a la cápsula: entra desde el lado de la pestaña elegida.
            AnimatedContent(
                targetState = tab,
                transitionSpec = { tabContentTransform((targetState.ordinal - initialState.ordinal).sign) },
                modifier = Modifier.fillMaxSize(),
                label = "library-tab",
            ) { shown ->
                Box(Modifier.fadeWithoutLayer(this, TAB_CONTENT_MS)) {
                    LibraryTabContent(
                        tab = shown,
                        viewModel = viewModel,
                        grid = grid,
                        onCreate = { creating = true },
                        onImport = { importFile.launchOrTell(context, PLAYLIST_FILE_TYPES) },
                        onImportLink = onImportLink,
                        onImportApp = { onImportFile("") },
                        onOpenPlaylist = onOpenPlaylist,
                        onOpenCollection = onOpenCollection,
                        onChooseFolders = onChooseFolders,
                        downloads = downloads,
                    )
                }
            }
        }
    }

    if (creating) {
        PlaylistDialog(
            title = stringResource(R.string.playlist_new),
            confirmLabel = stringResource(R.string.action_create),
            onConfirm = { name, description ->
                creating = false
                viewModel.createPlaylist(name, description, onOpenPlaylist)
            },
            onDismiss = { creating = false },
        )
    }
}

/** Lo que muestra cada pestaña de la biblioteca. */
@Composable
private fun LibraryTabContent(
    tab: LibraryTab,
    viewModel: LibraryViewModel,
    grid: Boolean,
    onCreate: () -> Unit,
    onImport: () -> Unit,
    onImportLink: () -> Unit,
    onImportApp: () -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    onOpenCollection: (CollectionType, String?) -> Unit,
    onChooseFolders: () -> Unit,
    downloads: @Composable () -> Unit,
) {
    when (tab) {
        LibraryTab.DOWNLOADS -> downloads()

        LibraryTab.PLAYLISTS -> {
            val playlists by viewModel.playlists.collectAsStateWithLifecycle()
            val selection by viewModel.playlistPicker.selection.collectAsStateWithLifecycle()
            PlaylistsTab(
                playlists = playlists,
                grid = grid,
                selection = selection,
                onToggle = viewModel.playlistPicker::toggle,
                onCreate = onCreate,
                onImport = onImport,
                onImportLink = onImportLink,
                onImportApp = onImportApp,
                onOpenLiked = { onOpenCollection(CollectionType.LIKED, null) },
                onOpen = onOpenPlaylist,
            )
        }

        LibraryTab.SONGS -> {
            val songs = viewModel.songPages.collectAsLazyPagingItems()
            val selection by viewModel.selection.collectAsStateWithLifecycle()
            val sort by viewModel.sort.collectAsStateWithLifecycle()
            val hiResOnly by viewModel.hiResOnly.collectAsStateWithLifecycle()
            SongsTab(
                songs = songs,
                allSongs = viewModel::allSongs,
                sort = sort,
                hiResOnly = hiResOnly,
                onToggleHiRes = viewModel::toggleHiResOnly,
                selection = selection,
                onSort = viewModel::setSort,
                onToggleSelection = viewModel::toggleSelection,
            )
        }

        LibraryTab.ALBUMS -> {
            val albums by viewModel.albums.collectAsStateWithLifecycle()
            GroupList(
                items = albums?.map {
                    GroupItem(
                        it.id.toString(),
                        it.title,
                        joinSubtitle(artistOrUnknown(it.artist), it.year?.toString()),
                        it.artworkUri,
                        coverKey = CoverKey.album(it.id),
                    )
                },
                grid = grid,
                onClick = { onOpenCollection(CollectionType.ALBUM, it) },
            )
        }

        LibraryTab.ARTISTS -> {
            val artists by viewModel.artists.collectAsStateWithLifecycle()
            GroupList(
                items = artists?.map {
                    GroupItem(
                        it.name,
                        artistOrUnknown(it.name),
                        songCount(it.trackCount),
                        it.artworkUri,
                        circle = true,
                        coverKey = CoverKey.artist(it.name),
                    )
                },
                grid = grid,
                onClick = { onOpenCollection(CollectionType.ARTIST, it) },
            )
        }

        LibraryTab.GENRES -> {
            val genres by viewModel.genres.collectAsStateWithLifecycle()
            GroupList(
                items = genres?.map {
                    GroupItem(it.name, it.name, songCount(it.trackCount), it.artworkUri, coverKey = CoverKey.genre(it.name))
                },
                grid = grid,
                onClick = { onOpenCollection(CollectionType.GENRE, it) },
            )
        }

        LibraryTab.FOLDERS -> {
            FoldersTab(
                viewModel = viewModel,
                onOpenFolder = { onOpenCollection(CollectionType.FOLDER, it) },
                onChooseFolders = onChooseFolders,
            ) { items, onClick -> GroupList(items, grid, onClick = onClick) }
        }
    }
}

/** Borrar las listas elegidas, con "Deshacer". [scope] es el de la pantalla: el borrado sigue al cerrarse este cuadro. */
@Composable
private fun DeletePlaylistsDialog(count: Int, picker: PlaylistPicker, scope: CoroutineScope, onDismiss: () -> Unit) {
    val messenger = LocalMessenger.current
    val deletedText = pluralStringResource(LibraryR.plurals.playlists_deleted, count, count)
    val undoText = stringResource(LibraryR.string.playlists_undo)
    SonoraDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(LibraryR.plurals.playlists_delete_title, count, count)) },
        text = { Text(stringResource(LibraryR.string.playlists_delete_text)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                scope.launch {
                    val removed = picker.deleteSelected()
                    if (removed.isNotEmpty()) messenger.show(deletedText, undoText) { picker.restore(removed) }
                }
            }) { Text(stringResource(LibraryR.string.playlists_delete_confirm), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryTopBar(
    grid: Boolean,
    showGridToggle: Boolean,
    onToggleGrid: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    SonoraTopBar(
        title = { TopBarTitle(stringResource(R.string.nav_library)) },
        actions = {
            if (showGridToggle) {
                LiquidIconButton(
                    icon = if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                    contentDescription = stringResource(if (grid) LibraryR.string.action_list_view else LibraryR.string.action_grid_view),
                    onClick = onToggleGrid,
                )
            }
            LiquidIconButton(Icons.Rounded.Search, stringResource(R.string.action_search), onClick = onOpenSearch)
            LiquidIconButton(Icons.Rounded.Settings, stringResource(R.string.action_settings), onClick = onOpenSettings)
        },
    )
}

/** Elegir listas: cuántas, "Todas" y borrar (con confirmación y "Deshacer"). */
@Composable
private fun PlaylistSelectionTopBar(count: Int, onClear: () -> Unit, onSelectAll: () -> Unit, onDelete: () -> Unit) {
    SonoraTopBar(
        navigationIcon = { LiquidIconButton(Icons.Rounded.Close, stringResource(R.string.action_close), onClick = onClear) },
        title = { SelectedCount(count) },
        actions = {
            LiquidIconButton(Icons.Rounded.SelectAll, stringResource(LibraryR.string.playlists_select_all), onClick = onSelectAll)
            LiquidIconButton(Icons.Rounded.Delete, stringResource(LibraryR.string.playlists_delete_confirm), onClick = onDelete)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(selected: List<Track>, onClear: () -> Unit) {
    val actions = LocalTrackActions.current
    var menuOpen by remember { mutableStateOf(false) }
    SonoraTopBar(
        navigationIcon = {
            LiquidIconButton(Icons.Rounded.Close, stringResource(R.string.action_close), onClick = onClear)
        },
        title = { SelectedCount(selected.size) },
        actions = {
            LiquidIconButton(Icons.Rounded.SkipNext, stringResource(R.string.action_play_next), onClick = {
                actions.playNext(selected)
                onClear()
            })
            LiquidIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.action_save_to_playlist), onClick = {
                actions.saveToPlaylist(selected)
                onClear()
            })
            // Lo demás va en ⋮: con cuatro botones el título quedaba tan angosto que se partía letra por letra.
            Box {
                LiquidIconButton(Icons.Rounded.MoreVert, stringResource(R.string.action_more), onClick = { menuOpen = true })
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_add_to_queue)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            actions.addToQueue(selected)
                            onClear()
                        },
                    )
                    // Para limpiar de una vez lo que se coló (notas de voz, grabaciones): borra los archivos del teléfono.
                    if (selected.any { !it.isRemote }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete_from_device), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            },
                            onClick = {
                                menuOpen = false
                                actions.deleteFromDevice(selected)
                                onClear()
                            },
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun TabChips(selected: LibraryTab, onSelect: (LibraryTab) -> Unit) {
    GlassChipGroup(options = LibraryTab.entries, selected = selected, onSelect = onSelect, label = { stringResource(it.label) })
}

private val LibraryTab.label: Int
    get() = when (this) {
        LibraryTab.PLAYLISTS -> R.string.library_playlists
        LibraryTab.SONGS -> R.string.library_songs
        LibraryTab.DOWNLOADS -> R.string.library_downloads
        LibraryTab.ALBUMS -> R.string.library_albums
        LibraryTab.ARTISTS -> R.string.library_artists
        LibraryTab.GENRES -> LibraryR.string.library_genres
        LibraryTab.FOLDERS -> LibraryR.string.library_folders
    }

@Composable
private fun Loading() {
    SkeletonTrackList(Modifier.fillMaxSize())
}

@Composable
private fun EmptyTab() {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(LibraryR.string.library_empty),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlaylistsTab(
    playlists: List<Playlist>?,
    grid: Boolean,
    selection: Set<PlaylistId>,
    onToggle: (PlaylistId) -> Unit,
    onCreate: () -> Unit,
    onImport: () -> Unit,
    onImportLink: () -> Unit,
    onImportApp: () -> Unit,
    onOpenLiked: () -> Unit,
    onOpen: (PlaylistId) -> Unit,
) {
    if (playlists == null) return Loading()
    var importMenu by remember { mutableStateOf(false) }
    Column {
        Row(Modifier.padding(horizontal = 8.dp)) {
            TextButton(onClick = onCreate) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text(stringResource(R.string.playlist_new), modifier = Modifier.padding(start = 8.dp))
            }
            // Importar: de un enlace de YouTube Music o Spotify, de otra app (con sus pasos) o de un archivo.
            Box {
                TextButton(onClick = { importMenu = true }) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null)
                    Text(stringResource(LibraryR.string.playlist_import), modifier = Modifier.padding(start = 8.dp))
                }
                DropdownMenu(expanded = importMenu, onDismissRequest = { importMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(LibraryR.string.playlist_import_link)) },
                        leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                        onClick = {
                            importMenu = false
                            onImportLink()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(LibraryR.string.playlist_import_app)) },
                        leadingIcon = { Icon(Icons.Rounded.LibraryAdd, contentDescription = null) },
                        onClick = {
                            importMenu = false
                            onImportApp()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(LibraryR.string.playlist_import_file)) },
                        leadingIcon = { Icon(Icons.Rounded.FileOpen, contentDescription = null) },
                        onClick = {
                            importMenu = false
                            onImport()
                        },
                    )
                }
            }
        }
        val liked = GroupItem(LIKED_KEY, stringResource(LibraryR.string.library_liked_songs), null, null, liked = true)
        val items = listOf(liked) + playlists.map {
            GroupItem(
                it.id.value.toString(),
                it.name,
                playlistSubtitle(it),
                it.artwork.firstOrNull(),
                collage = it.artwork,
                coverKey = CoverKey.playlist(it.id.value),
            )
        }
        // Mantener presionada una lista empieza a elegir (para borrar varias sin entrar); "Me gusta" no se elige.
        val selecting = selection.isNotEmpty()
        GroupList(
            items = items,
            grid = grid,
            selectedKeys = selection.mapTo(HashSet()) { it.value.toString() },
            onLongClick = { key -> key.toLongOrNull()?.let { onToggle(PlaylistId(it)) } },
        ) { key ->
            val id = key.toLongOrNull()?.let(::PlaylistId)
            when {
                selecting && id != null -> onToggle(id)
                selecting -> Unit
                key == LIKED_KEY -> onOpenLiked()
                id != null -> onOpen(id)
            }
        }
    }
}

@Composable
private fun SongsTab(
    songs: LazyPagingItems<Track>,
    allSongs: suspend () -> List<Track>,
    sort: TrackSort,
    hiResOnly: Boolean,
    onToggleHiRes: () -> Unit,
    selection: Set<TrackId>,
    onSort: (TrackSort) -> Unit,
    onToggleSelection: (TrackId) -> Unit,
) {
    RetryWhileFailing(songs)
    if (songs.itemCount == 0 && songs.loadState.refresh !is LoadState.NotLoading) return Loading()
    val actions = LocalTrackActions.current
    val scope = rememberSafeScope()
    val selecting = selection.isNotEmpty()
    val listState = rememberLazyListState()
    val letter: ((Int) -> String?)? = if (sort == TrackSort.TITLE) {
        { row ->
            (row - 1).takeIf { it in 0 until songs.itemCount }?.let { songs.peek(it)?.title?.firstOrNull()?.uppercaseChar()?.toString() }
        }
    } else {
        null
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(
                bottom =
                    LocalFloatingBarsPadding.current + 24.dp,
            ),
        ) {
            item(key = "sort") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SortRow(sort, onSort)
                    GlassChip(selected = hiResOnly, onClick = onToggleHiRes, label = stringResource(LibraryR.string.filter_hi_res))
                }
            }
            items(count = songs.itemCount, key = songs.itemKey { it.id.value }) { index ->
                // Con la página aún sin cargar, la fila se ve como esqueleto un instante.
                val track = songs[index] ?: return@items SkeletonTrackRow()
                TrackRow(
                    track = track,
                    selected = track.id in selection,
                    onClick = {
                        if (selecting) onToggleSelection(track.id) else scope.launch { actions.play(allSongs(), index) }
                    },
                    onLongClick = { onToggleSelection(track.id) },
                    onMoreClick = if (selecting) null else ({ actions.openMenu(track) }),
                )
            }
        }
        FastScrollbar(listState, Modifier.align(Alignment.CenterEnd).padding(bottom = LocalFloatingBarsPadding.current), label = letter)
    }
}

@Composable
private fun SortRow(sort: TrackSort, onSort: (TrackSort) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 8.dp)) {
        TextButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = stringResource(LibraryR.string.action_sort))
            Text(stringResource(sort.label), modifier = Modifier.padding(start = 8.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            TrackSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.label)) },
                    onClick = {
                        open = false
                        onSort(option)
                    },
                )
            }
        }
    }
}

private val TrackSort.label: Int
    get() = when (this) {
        TrackSort.TITLE -> LibraryR.string.sort_title
        TrackSort.RECENTLY_ADDED -> LibraryR.string.sort_recently_added
        TrackSort.MOST_PLAYED -> LibraryR.string.sort_most_played
    }

internal data class GroupItem(
    val key: String,
    val title: String,
    val subtitle: String?,
    val artworkUri: String?,
    val circle: Boolean = false,
    val folder: Boolean = false,
    val liked: Boolean = false,
    val collage: List<String> = emptyList(),
    /** Con la que su portada viaja a la pantalla que abre; null: no viaja. */
    val coverKey: String? = null,
)

@Composable
private fun GroupArtwork(item: GroupItem, place: Modifier) {
    val shape = if (item.circle) CircleShape else MaterialTheme.shapes.small
    val art = item.collage.ifEmpty { listOfNotNull(item.artworkUri) }
    val modifier = item.coverKey?.let { place.travellingCover(it, art, shape) } ?: place
    val placeholder = when {
        item.liked -> Icons.Rounded.Favorite
        item.folder -> Icons.Rounded.Folder
        item.circle -> Icons.Rounded.Person
        else -> Icons.AutoMirrored.Rounded.QueueMusic
    }
    if (item.collage.size >= COLLAGE_SIZE) {
        CollageArtwork(item.collage, contentDescription = null, modifier = modifier, shape = shape)
    } else {
        Artwork(item.artworkUri, contentDescription = null, modifier = modifier, shape = shape, placeholder = placeholder)
    }
}

@Composable
private fun GroupList(
    items: List<GroupItem>?,
    grid: Boolean,
    selectedKeys: Set<String> = emptySet(),
    onLongClick: ((String) -> Unit)? = null,
    onClick: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    when {
        items == null -> Loading()

        items.isEmpty() -> EmptyTab()

        grid -> Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(GRID_CELL_MIN),
                state = gridState,
                contentPadding = PaddingValues(
                    start = Dimens.ScreenPadding,
                    top = Dimens.ScreenPadding,
                    end = Dimens.ScreenPadding,
                    bottom = Dimens.ScreenPadding + LocalFloatingBarsPadding.current,
                ),
                horizontalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
                verticalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items, key = { it.key }) { item ->
                    MediaCard(
                        item.title,
                        item.subtitle,
                        onClick = { onClick(item.key) },
                        width = null,
                        onLongClick = onLongClick?.takeIf { item.key != LIKED_KEY }?.let { { it(item.key) } },
                        selected = item.key in selectedKeys,
                    ) {
                        GroupArtwork(item, it)
                    }
                }
            }
            FastScrollbar(gridState, Modifier.align(Alignment.CenterEnd).padding(bottom = LocalFloatingBarsPadding.current))
        }

        else -> Box(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(
                    bottom =
                        LocalFloatingBarsPadding.current + 24.dp,
                ),
            ) {
                items(items, key = { it.key }) { item ->
                    CollectionRow(
                        item.title,
                        item.subtitle,
                        onClick = { onClick(item.key) },
                        onLongClick = onLongClick?.takeIf { item.key != LIKED_KEY }?.let { { it(item.key) } },
                        selected = item.key in selectedKeys,
                    ) {
                        GroupArtwork(item, it)
                    }
                }
            }
            FastScrollbar(listState, Modifier.align(Alignment.CenterEnd).padding(bottom = LocalFloatingBarsPadding.current))
        }
    }
}

private const val LIKED_KEY = "__liked__"
private const val COLLAGE_SIZE = 4
private val GRID_CELL_MIN = 150.dp

/** M3U y CSV llegan con tipos MIME distintos según la app que los creó. */
private val PLAYLIST_FILE_TYPES = arrayOf(
    "audio/x-mpegurl",
    "audio/mpegurl",
    "application/x-mpegurl",
    "application/vnd.apple.mpegurl",
    "text/csv",
    "text/comma-separated-values",
    "text/plain",
    "application/octet-stream",
)
