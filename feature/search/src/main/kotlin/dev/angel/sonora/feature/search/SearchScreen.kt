package dev.angel.sonora.feature.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.SearchResults
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.TrackActions
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.CollageArtwork
import dev.angel.sonora.core.ui.component.CollectionRow
import dev.angel.sonora.core.ui.component.DelayedSkeleton
import dev.angel.sonora.core.ui.component.RemoteTrackRow
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonTrackRow
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.format.sourceLabel
import dev.angel.sonora.core.ui.glass.GlassChipGroup
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.theme.Dimens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchRoute(
    onBack: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
                title = {
                    TextField(
                        value = query,
                        onValueChange = viewModel::onQueryChange,
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboard?.hide()
                                viewModel.remember()
                            },
                        ),
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onQueryChange("") }) {
                                    Icon(Icons.Rounded.Close, stringResource(R.string.action_clear))
                                }
                            }
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 12.dp)
                            .liquidGlass(CircleShape)
                            .focusRequester(focus),
                    )
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (query.isNotBlank()) {
                SuggestionRow(suggestions, viewModel::useSuggestion)
                FilterChips(filter, viewModel::onFilterChange)
            }
            val localEmpty = results.isEmpty || filter == SearchFilter.ONLINE
            val onlineEmpty = online.results.isEmpty && !online.loading
            when {
                query.isBlank() -> RecentSearches(recent, viewModel::useSuggestion, viewModel::forget, viewModel::clearRecent)

                results.query == query && online.query == query && localEmpty && onlineEmpty -> Box(
                    Modifier.fillMaxSize().padding(32.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Text(
                        text = stringResource(R.string.search_no_results, query),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> Results(
                    results = results,
                    online = online,
                    filter = filter,
                    // Usar un resultado cuenta como búsqueda hecha (aunque no se haya tocado "Buscar").
                    onUsed = { viewModel.remember() },
                    onRetryOnline = viewModel::retryOnline,
                    onOpenAlbum = onOpenAlbum,
                    onOpenArtist = onOpenArtist,
                    onOpenPlaylist = onOpenPlaylist,
                )
            }
        }
    }
}

@Composable
private fun FilterChips(selected: SearchFilter, onSelect: (SearchFilter) -> Unit) {
    GlassChipGroup(options = SearchFilter.entries, selected = selected, onSelect = onSelect, label = { stringResource(it.label) })
}

private val SearchFilter.label: Int
    get() = when (this) {
        SearchFilter.ALL -> R.string.filter_all
        SearchFilter.SONGS -> R.string.library_songs
        SearchFilter.ALBUMS -> R.string.library_albums
        SearchFilter.ARTISTS -> R.string.library_artists
        SearchFilter.PLAYLISTS -> R.string.library_playlists
        SearchFilter.ONLINE -> R.string.filter_online
    }

@Composable
private fun Results(
    results: SearchResults,
    online: OnlineState,
    filter: SearchFilter,
    onUsed: () -> Unit,
    onRetryOnline: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
) {
    val actions = LocalTrackActions.current
    val show = { section: SearchFilter -> filter == SearchFilter.ALL || filter == section }
    val showOnline = filter == SearchFilter.ALL || filter == SearchFilter.ONLINE
    // En "Todo" se muestran unas pocas por sección, como YouTube Music.
    val limit = if (filter == SearchFilter.ALL) PREVIEW_PER_SECTION else Int.MAX_VALUE

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp)) {
        if (show(SearchFilter.SONGS) && results.tracks.isNotEmpty()) {
            item(key = "h_songs") { SectionHeader(stringResource(R.string.library_songs)) }
            itemsIndexed(results.tracks.take(limit), key = { _, t -> "t${t.id.value}" }) { index, track ->
                TrackRow(
                    track = track,
                    onClick = {
                        onUsed()
                        actions.play(results.tracks, index)
                    },
                    onMoreClick = { actions.openMenu(track) },
                )
            }
        }
        if (show(SearchFilter.ALBUMS) && results.albums.isNotEmpty()) {
            item(key = "h_albums") { SectionHeader(stringResource(R.string.library_albums)) }
            items(results.albums.take(limit), key = { "a${it.id}" }) { album ->
                CollectionRow(album.title, artistOrUnknown(album.artist), onClick = {
                    onUsed()
                    onOpenAlbum(album.id)
                }) {
                    Artwork(album.artworkUri, null, it, placeholder = Icons.Rounded.Album)
                }
            }
        }
        if (show(SearchFilter.ARTISTS) && results.artists.isNotEmpty()) {
            item(key = "h_artists") { SectionHeader(stringResource(R.string.library_artists)) }
            items(results.artists.take(limit), key = { "r${it.name}" }) { artist ->
                CollectionRow(artist.name, null, onClick = {
                    onUsed()
                    onOpenArtist(artist.name)
                }) {
                    Artwork(artist.artworkUri, null, it, shape = CircleShape, placeholder = Icons.Rounded.Person)
                }
            }
        }
        if (show(SearchFilter.PLAYLISTS) && results.playlists.isNotEmpty()) {
            item(key = "h_playlists") { SectionHeader(stringResource(R.string.library_playlists)) }
            items(results.playlists.take(limit), key = { "p${it.id.value}" }) { playlist ->
                CollectionRow(playlist.name, songCount(playlist.trackCount), onClick = {
                    onUsed()
                    onOpenPlaylist(playlist.id)
                }) {
                    if (playlist.artwork.isEmpty()) {
                        Artwork(null, null, it, placeholder = Icons.AutoMirrored.Rounded.QueueMusic)
                    } else {
                        CollageArtwork(playlist.artwork, null, it)
                    }
                }
            }
        }
        // Artista encontrado en línea que no está en tu biblioteca: abre su perfil con sus álbumes (cuadrícula).
        val onlineArtist = onlineArtist(online, results)
        if ((show(SearchFilter.ARTISTS) || showOnline) && onlineArtist != null) {
            item(key = "online_artist") {
                CollectionRow(onlineArtist.first, stringResource(R.string.search_artist_online), onClick = {
                    onUsed()
                    onOpenArtist(onlineArtist.first)
                }) {
                    Artwork(onlineArtist.second, null, it, shape = CircleShape, placeholder = Icons.Rounded.Person)
                }
            }
        }
        if (showOnline) onlineResults(online, actions, onUsed, onRetryOnline)
    }
}

/** (nombre, carátula) del artista buscado si aparece en los resultados en línea y no está ya en la biblioteca. */
private fun onlineArtist(online: OnlineState, results: SearchResults): Pair<String, String?>? {
    val query = online.query.trim()
    if (query.length < 2) return null
    val match = online.results.bySource.values.flatten().firstOrNull { it.artist.equals(query, ignoreCase = true) }
        ?: online.results.bySource.values.flatten()
            .groupBy { it.artist.lowercase() }
            .filterKeys { it.contains(query.lowercase()) }
            .maxByOrNull { it.value.size }
            ?.value?.first()
        ?: return null
    if (results.artists.any { it.name.equals(match.artist, ignoreCase = true) }) return null
    return match.artist to match.artworkUrl
}

/** Resultados de los catálogos en línea, una sección por fuente (Audius, Jamendo, YouTube). */
private fun LazyListScope.onlineResults(online: OnlineState, actions: TrackActions, onUsed: () -> Unit, onRetry: () -> Unit) {
    online.results.bySource.forEach { (source, tracks) ->
        if (tracks.isEmpty()) return@forEach
        item(key = "h_online_${source.key}") { SectionHeader(sourceLabel(source)) }
        itemsIndexed(tracks, key = { _, t -> "o_${t.source.key}_${t.sourceId}" }) { index, track ->
            RemoteTrackRow(
                track = track,
                onClick = {
                    onUsed()
                    actions.playRemote(tracks, index)
                },
                onMoreClick = { actions.openRemoteMenu(track) },
            )
        }
    }
    when {
        online.results.offline -> item(key = "online_offline") { OnlineNote(stringResource(R.string.search_offline), onRetry) }

        online.loading -> item(key = "online_loading") {
            DelayedSkeleton { Column { repeat(ONLINE_SKELETON_ROWS) { SkeletonTrackRow() } } }
        }

        online.results.failed.isNotEmpty() -> item(key = "online_failed") {
            OnlineNote(stringResource(R.string.search_online_failed, online.results.failed.map { sourceLabel(it) }.joinToString()), onRetry)
        }
    }
}

private const val ONLINE_SKELETON_ROWS = 3

/** Aviso de la búsqueda en línea (sin red, un catálogo que no respondió) con su "Reintentar". */
@Composable
private fun OnlineNote(text: String, onRetry: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = Dimens.ScreenPadding, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
    }
}

private const val PREVIEW_PER_SECTION = 5
