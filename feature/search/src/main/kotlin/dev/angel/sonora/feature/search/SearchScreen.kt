package dev.angel.sonora.feature.search

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.AlbumSummary
import dev.angel.sonora.core.domain.model.ArtistSummary
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SearchRelevance
import dev.angel.sonora.core.domain.model.SearchResults
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.domain.streaming.OnlineArtist
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalCanStream
import dev.angel.sonora.core.ui.actions.LocalDownloadedOnly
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
import dev.angel.sonora.core.ui.flight.CoverKey
import dev.angel.sonora.core.ui.flight.travellingCover
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.playlistSubtitle
import dev.angel.sonora.core.ui.glass.GlassChipGroup
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.search.R as SearchR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchRoute(
    onBack: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    online: OnlineNavigation,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val onlineState by viewModel.online.collectAsStateWithLifecycle()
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
                        placeholder = { Text(stringResource(SearchR.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
            val onlineEmpty = onlineState.isEmpty && !onlineState.loading
            when {
                query.isBlank() -> RecentSearches(recent, viewModel::useSuggestion, viewModel::forget, viewModel::clearRecent)

                results.query == query && onlineState.query == query && localEmpty && onlineEmpty -> Box(
                    Modifier.fillMaxSize().padding(32.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Text(
                        text = stringResource(SearchR.string.search_no_results, query),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> Results(
                    results = results,
                    online = onlineState,
                    filter = filter,
                    // Usar un resultado cuenta como búsqueda hecha (aunque no se haya tocado "Buscar").
                    onUsed = { viewModel.remember() },
                    onRetryOnline = viewModel::retryOnline,
                    onAsTyped = viewModel::searchAsTyped,
                    onOpenAlbum = onOpenAlbum,
                    onOpenArtist = onOpenArtist,
                    onOpenPlaylist = onOpenPlaylist,
                    navigation = online,
                )
            }
        }
    }
}

/** Internet contestó y no tiene nada. Sin red o con YouTube caído no se dice "Sin resultados": sale el aviso con Reintentar. */
internal val OnlineState.isEmpty: Boolean
    get() = results.isEmpty && albums.isEmpty() && artists.isEmpty() && browserAnswered && TrackSource.YOUTUBE !in results.failed

@Composable
private fun FilterChips(selected: SearchFilter, onSelect: (SearchFilter) -> Unit) {
    GlassChipGroup(options = SearchFilter.entries, selected = selected, onSelect = onSelect, label = { stringResource(it.label) })
}

private val SearchFilter.label: Int
    get() = when (this) {
        SearchFilter.ALL -> SearchR.string.filter_all
        SearchFilter.SONGS -> R.string.library_songs
        SearchFilter.ALBUMS -> R.string.library_albums
        SearchFilter.ARTISTS -> R.string.library_artists
        SearchFilter.PLAYLISTS -> R.string.library_playlists
        SearchFilter.ONLINE -> SearchR.string.filter_online
    }

@Composable
private fun Results(
    results: SearchResults,
    online: OnlineState,
    filter: SearchFilter,
    onUsed: () -> Unit,
    onRetryOnline: () -> Unit,
    onAsTyped: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    navigation: OnlineNavigation,
) {
    val actions = LocalTrackActions.current
    val show = { section: SearchFilter -> filter == SearchFilter.ALL || filter == section }
    // Cada pestaña junta lo del teléfono y lo de internet; "En línea" solo lo de internet.
    val withOnline = { section: SearchFilter -> show(section) || filter == SearchFilter.ONLINE }
    val local = filter != SearchFilter.ONLINE
    // En "Todo" se muestran unas pocas por sección, como YouTube Music.
    val limit = if (filter == SearchFilter.ALL) PREVIEW_PER_SECTION else Int.MAX_VALUE
    val open = OpenActions(onUsed, onOpenAlbum, onOpenArtist, onOpenPlaylist, navigation)
    val localAlbums = if (local && show(SearchFilter.ALBUMS)) results.albums.take(limit) else emptyList()
    val localArtists = if (local && show(SearchFilter.ARTISTS)) results.artists.take(limit) else emptyList()

    // Los resultados llegan por partes (teléfono, álbumes, artistas y cada catálogo en línea). LazyColumn deja a la vista
    // el elemento que estaba arriba, así que lo que llegaba antes lo empujaba hacia abajo y la lista se veía empezar a la
    // mitad. Mientras no se desplace a mano se queda arriba; otra búsqueda u otra pestaña vuelve a empezar arriba. Se
    // recuerda también al abrir un álbum o un artista: al volver, la lista sigue donde estaba (antes se subía sola).
    val listState = rememberLazyListState()
    val searchKey = results.query to filter
    val currentKey by rememberUpdatedState(searchKey)
    var scrolledFor by rememberSaveable { mutableStateOf<Pair<String, SearchFilter>?>(null) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) scrolledFor = currentKey }
    }
    LaunchedEffect(results, online, filter) { if (scrolledFor != searchKey) listState.scrollToItem(0) }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
    ) {
        // "shakria": se dice que se buscó "shakira", por si de verdad era lo otro.
        online.searched.takeIf { online.query == results.query && it != online.query.trim() }?.let { fixed ->
            item(key = "corrected") { CorrectedNote(fixed, online.query.trim(), onAsTyped) }
        }
        // Como una búsqueda normal: primero las canciones de internet, luego las tuyas que no salieron ahí, y después
        // álbumes, artistas y listas. Tocar una canción arma un mix a partir de ella (no sigue con los demás resultados).
        val songs = if (withOnline(SearchFilter.SONGS)) {
            val most = if (filter == SearchFilter.ALL) SONGS_PREVIEW else Int.MAX_VALUE
            onlineResults(online, if (local) results.tracks else emptyList(), actions, onUsed, onRetryOnline, most)
        } else {
            if (filter == SearchFilter.ALBUMS || filter == SearchFilter.ARTISTS) {
                onlineStatus(online, online.browserLoading, online.browserFailed, onRetryOnline)
            }
            emptyList()
        }
        if (local && show(SearchFilter.SONGS)) {
            val above = songs.mapNotNullTo(HashSet()) { (it as? SongResult.Mine)?.track?.id }
            val mine = results.tracks.filterNot { it.id in above }.take(limit)
            if (mine.isNotEmpty()) {
                item(key = "h_songs") {
                    val title = when {
                        // Lo escrito no está; esto es lo que más se le parece.
                        results.similarTo != null && results.similarTo != online.searched -> SearchR.string.search_similar_in_library

                        songs.isEmpty() -> R.string.library_songs

                        else -> SearchR.string.search_in_library
                    }
                    SectionHeader(stringResource(title))
                }
                items(mine, key = { "t${it.id.value}" }) { track -> MyTrackRow(track, actions, onUsed) }
            }
        }
        albums(localAlbums, online.albumsIf(withOnline(SearchFilter.ALBUMS), limit), open)
        artists(localArtists, online.artistsIf(withOnline(SearchFilter.ARTISTS), limit), open)
        if (local && show(SearchFilter.PLAYLISTS)) playlists(results, limit, actions, open)
        emptyTabText(filter, results, online)?.let { text ->
            item(key = "tab_empty") {
                Text(
                    text = stringResource(text, results.query),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
        }
    }
}

/**
 * El aviso de una pestaña que quedó sin nada, ya sin nada cargando. Antes quedaba en blanco y parecía que no terminaba
 * de cargar ("Listas" con Nirvana, 19/12): el aviso de "Sin resultados" solo salía si no había nada en ninguna pestaña.
 * "Todo" no lo necesita (ese caso es justo el de "Sin resultados").
 */
private fun emptyTabText(filter: SearchFilter, results: SearchResults, online: OnlineState): Int? {
    // Listas es solo del teléfono: no espera a internet.
    val loading = if (filter == SearchFilter.ALBUMS || filter == SearchFilter.ARTISTS) online.browserLoading else online.loading
    val settled = filter == SearchFilter.PLAYLISTS || (!loading && online.query == results.query)
    return EMPTY_TAB_TEXT[filter]?.takeIf { settled && tabIsEmpty(filter, results, online) }
}

/** Sin canciones de internet, ni aviso de sin red o de un catálogo caído (esos ya se ven en la lista). */
private val OnlineState.noSongs: Boolean get() = results.isEmpty && !results.offline && results.failed.isEmpty()

/** YouTube Music contestó por los álbumes y artistas: solo entonces se puede decir que no hay. */
private val OnlineState.browserAnswered: Boolean get() = !browserFailed && !results.offline

private val OnlineState.noAlbums: Boolean get() = albums.isEmpty() && browserAnswered

private val OnlineState.noArtists: Boolean get() = artists.isEmpty() && browserAnswered

private fun tabIsEmpty(filter: SearchFilter, results: SearchResults, online: OnlineState): Boolean {
    val noOnlineSongs = online.noSongs
    return when (filter) {
        SearchFilter.ALL -> false
        SearchFilter.SONGS -> results.tracks.isEmpty() && noOnlineSongs
        SearchFilter.ALBUMS -> results.albums.isEmpty() && online.noAlbums
        SearchFilter.ARTISTS -> results.artists.isEmpty() && online.noArtists
        SearchFilter.PLAYLISTS -> results.playlists.isEmpty() && results.playlistHits.isEmpty()
        SearchFilter.ONLINE -> noOnlineSongs && online.noAlbums && online.noArtists
    }
}

private val EMPTY_TAB_TEXT = mapOf(
    SearchFilter.SONGS to SearchR.string.search_tab_no_songs,
    SearchFilter.ALBUMS to SearchR.string.search_tab_no_albums,
    SearchFilter.ARTISTS to SearchR.string.search_tab_no_artists,
    SearchFilter.PLAYLISTS to SearchR.string.search_tab_no_playlists,
    SearchFilter.ONLINE to SearchR.string.search_tab_no_online,
)

private fun OnlineState.albumsIf(visible: Boolean, limit: Int) = if (visible) albums.take(limit) else emptyList()

private fun OnlineState.artistsIf(visible: Boolean, limit: Int) = if (visible) artists.take(limit) else emptyList()

/** A dónde lleva tocar un resultado (y que cuente como búsqueda hecha). */
private class OpenActions(
    val used: () -> Unit,
    val album: (Long) -> Unit,
    val artist: (String) -> Unit,
    val playlist: (PlaylistId) -> Unit,
    val online: OnlineNavigation,
)

private fun LazyListScope.albums(local: List<AlbumSummary>, online: List<OnlineAlbum>, open: OpenActions) {
    if (local.isEmpty() && online.isEmpty()) return
    item(key = "h_albums") { SectionHeader(stringResource(R.string.library_albums)) }
    items(local, key = { "a${it.id}" }) { album ->
        CollectionRow(album.title, artistOrUnknown(album.artist), onClick = {
            open.used()
            open.album(album.id)
        }) {
            val place = it.travellingCover(CoverKey.album(album.id), listOfNotNull(album.artworkUri), MaterialTheme.shapes.small)
            Artwork(album.artworkUri, null, place, placeholder = Icons.Rounded.Album)
        }
    }
    items(online, key = { "oa${it.url}" }) { album ->
        CollectionRow(album.title, stringResource(SearchR.string.online_album_subtitle, album.artist), onClick = {
            open.used()
            open.online.openAlbum(album)
        }) {
            val place = it.travellingCover(CoverKey.online(album.url), listOfNotNull(album.artworkUrl), MaterialTheme.shapes.small)
            Artwork(album.artworkUrl, null, place, placeholder = Icons.Rounded.Album)
        }
    }
}

private fun LazyListScope.artists(local: List<ArtistSummary>, online: List<OnlineArtist>, open: OpenActions) {
    if (local.isEmpty() && online.isEmpty()) return
    item(key = "h_artists") { SectionHeader(stringResource(R.string.library_artists)) }
    items(local, key = { "r${it.name}" }) { artist ->
        CollectionRow(artist.name, null, onClick = {
            open.used()
            open.artist(artist.name)
        }) {
            val place = it.travellingCover(CoverKey.artist(artist.name), listOfNotNull(artist.artworkUri), CircleShape)
            Artwork(artist.artworkUri, null, place, shape = CircleShape, placeholder = Icons.Rounded.Person)
        }
    }
    items(online, key = { "or${it.url}" }) { artist ->
        CollectionRow(artist.name, stringResource(SearchR.string.online_artist_subtitle), onClick = {
            open.used()
            open.online.openArtist(artist)
        }) {
            Artwork(artist.artworkUrl, null, it, shape = CircleShape, placeholder = Icons.Rounded.Person)
        }
    }
}

/** Primero las listas que tienen la canción, con esa canción debajo; luego las que solo coinciden por nombre. */
private fun LazyListScope.playlists(results: SearchResults, limit: Int, actions: TrackActions, open: OpenActions) {
    val hits = results.playlistHits.take(limit)
    val byName = results.playlists.filter { named -> hits.none { it.playlist.id == named.id } }.take(limit)
    if (hits.isEmpty() && byName.isEmpty()) return
    item(key = "h_playlists") { SectionHeader(stringResource(R.string.library_playlists)) }
    hits.forEach { hit ->
        item(key = "ph${hit.playlist.id.value}") { PlaylistResult(hit.playlist, open) }
        itemsIndexed(hit.tracks, key = { _, t -> "ph${hit.playlist.id.value}_${t.id.value}" }) { index, track ->
            TrackRow(
                track = track,
                onClick = {
                    open.used()
                    actions.play(hit.tracks, index)
                },
                onMoreClick = { actions.openMenu(track) },
                modifier = Modifier.padding(start = NESTED_INDENT),
            )
        }
    }
    items(byName, key = { "p${it.id.value}" }) { playlist -> PlaylistResult(playlist, open) }
}

@Composable
private fun PlaylistResult(playlist: Playlist, open: OpenActions) {
    CollectionRow(playlist.name, playlistSubtitle(playlist), onClick = {
        open.used()
        open.playlist(playlist.id)
    }) {
        if (playlist.artwork.isEmpty()) {
            Artwork(null, null, it, placeholder = Icons.AutoMirrored.Rounded.QueueMusic)
        } else {
            CollageArtwork(
                playlist.artwork,
                null,
                it.travellingCover(CoverKey.playlist(playlist.id.value), playlist.artwork, MaterialTheme.shapes.small),
            )
        }
    }
}

private val NESTED_INDENT = 24.dp

/**
 * Las canciones de internet, arriba de todo, todas juntas y sin decir de qué catálogo vienen (antes, una sección
 * "YouTube", otra "Audius"…): a quien busca solo le importa lo que buscó. Tocar una suena ya y detrás llega su mix
 * (parecidas), no el resto de los resultados. La que ya tienes ([library]) sale como en la biblioteca y suena desde el teléfono.
 * Devuelve las que se ven, para no repetirlas en "En tu biblioteca".
 */
private fun LazyListScope.onlineResults(
    online: OnlineState,
    library: List<Track>,
    actions: TrackActions,
    onUsed: () -> Unit,
    onRetry: () -> Unit,
    limit: Int,
): List<SongResult> {
    // Una canción concreta ("artista + título" o el título exacto): solo esa y lo de su artista, no parecidas de otros.
    val merged = SearchRelevance.merge(online.searched, online.results.bySource)
        .distinctBy { sameSongKey(it.title, it.artist) }
        .distinctBy { it.source to it.sourceId }
    val found = SearchRelevance.focus(online.searched, merged, RemoteTrack::title, RemoteTrack::artist).take(limit)
    val songs = preferMine(found, library)
    if (songs.isNotEmpty()) {
        item(key = "h_online") { SectionHeader(stringResource(R.string.library_songs)) }
        items(songs, key = { it.key }) { song ->
            when (song) {
                is SongResult.Mine -> MyTrackRow(song.track, actions, onUsed)

                is SongResult.Online -> RemoteTrackRow(
                    track = song.track,
                    onClick = {
                        onUsed()
                        actions.playRemoteAsRadio(song.track)
                    },
                    onMoreClick = { actions.openRemoteMenu(song.track) },
                )
            }
        }
    }
    onlineStatus(online, online.loading, online.results.failed.isNotEmpty() || online.browserFailed, onRetry)
    return songs
}

private val SongResult.key: String
    get() = when (this) {
        is SongResult.Mine -> "t${track.id.value}"
        is SongResult.Online -> "o_${track.source.key}_${track.sourceId}"
    }

/** "Resultados de «shakira»", con la salida para quien sí quería lo que escribió. */
@Composable
private fun CorrectedNote(fixed: String, typed: String, onAsTyped: () -> Unit) {
    FlowRow(
        Modifier.padding(horizontal = Dimens.ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(SearchR.string.search_corrected, fixed), style = MaterialTheme.typography.bodyLarge)
        TextButton(onClick = onAsTyped, contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(SearchR.string.search_as_typed, typed))
        }
    }
}

/** Una canción de la biblioteca entre los resultados. */
@Composable
private fun MyTrackRow(track: Track, actions: TrackActions, onUsed: () -> Unit) {
    TrackRow(
        track = track,
        onClick = {
            onUsed()
            actions.playAsRadio(track)
        },
        onMoreClick = { actions.openMenu(track) },
    )
}

/** Cómo va lo de internet: sin red, cargando ([loading]) o con algo que no contestó ([failed]). */
private fun LazyListScope.onlineStatus(online: OnlineState, loading: Boolean, failed: Boolean, onRetry: () -> Unit) {
    when {
        online.results.offline -> item(key = "online_offline") { OfflineNote(onRetry) }

        loading -> item(key = "online_loading") {
            DelayedSkeleton { Column { repeat(ONLINE_SKELETON_ROWS) { SkeletonTrackRow() } } }
        }

        failed -> item(key = "online_failed") {
            OnlineNote(stringResource(SearchR.string.search_online_failed), onAction = onRetry)
        }
    }
}

private const val ONLINE_SKELETON_ROWS = 3

/** Sin red, o con "Solo descargadas" (entonces ofrece apagarlo). Al volver a haber internet, la búsqueda se repite sola. */
@Composable
private fun OfflineNote(onRetry: () -> Unit) {
    val canStream = LocalCanStream.current
    val retry by rememberUpdatedState(onRetry)
    LaunchedEffect(canStream) { if (canStream) retry() }
    if (LocalDownloadedOnly.current) {
        val actions = LocalTrackActions.current
        OnlineNote(
            stringResource(R.string.downloaded_only_notice),
            stringResource(R.string.downloaded_only_turn_off),
            actions::listenOnline,
        )
    } else {
        OnlineNote(stringResource(SearchR.string.search_offline), onAction = onRetry)
    }
}

/** Aviso de la búsqueda en línea (sin red, un catálogo que no respondió) con su "Reintentar". */
@Composable
private fun OnlineNote(text: String, action: String = stringResource(R.string.action_retry), onAction: () -> Unit) {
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
        TextButton(onClick = onAction) { Text(action) }
    }
}

private const val PREVIEW_PER_SECTION = 5

/** En "Todo" las canciones van primero y con más lugar que las demás secciones. */
private const val SONGS_PREVIEW = 8
