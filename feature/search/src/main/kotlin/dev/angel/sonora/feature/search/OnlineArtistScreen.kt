package dev.angel.sonora.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalCanStream
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.TrackActions
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.MediaCard
import dev.angel.sonora.core.ui.component.RemoteTrackRow
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonTrackRow
import dev.angel.sonora.core.ui.flight.CoverKey
import dev.angel.sonora.core.ui.flight.travellingCover
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.search.R as SearchR

@Composable
fun OnlineArtistRoute(onBack: () -> Unit, onOpenAlbum: (OnlineAlbum) -> Unit, viewModel: OnlineArtistViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = LocalTrackActions.current
    // Desde una canción (no desde Acceso rápido): pestañas "Álbumes" y "Canciones" (todas juntas).
    var tab by rememberSaveable { mutableIntStateOf(TAB_ALBUMS) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp)) {
        item(key = "header") {
            Column(Modifier.fillMaxWidth().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(8.dp)) {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                }
                Artwork(
                    viewModel.artworkUrl ?: state.photo,
                    null,
                    Modifier.size(ARTIST_PHOTO),
                    shape = CircleShape,
                    placeholder = Icons.Rounded.Person,
                )
                Text(
                    viewModel.name,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 12.dp),
                )
                // "Radio" junto a "Reproducir" (mejora 5.2 de la IA, ADR 0040): artistas parecidos y algo suyo. La página no
                // tenía menú propio; con red siempre se ofrece (sin la IA, la arma con lo de internet).
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.songs.isNotEmpty()) {
                        Button(onClick = { actions.playRemote(state.songs, 0, viewModel.name) }) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Text(stringResource(R.string.action_play), Modifier.padding(start = 6.dp))
                        }
                    }
                    if (!state.loading && LocalCanStream.current) {
                        OutlinedButton(onClick = { actions.startArtistRadio(viewModel.name) }) {
                            Icon(Icons.Rounded.Radio, null)
                            Text(stringResource(SearchR.string.artist_radio), Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
        }
        when {
            state.loading -> items(SKELETON_ROWS) { SkeletonTrackRow() }

            state.failed -> item(key = "failed") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(SearchR.string.online_album_load_failed),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::load) { Text(stringResource(R.string.action_retry)) }
                }
            }

            !viewModel.mix -> artistTabs(state, tab, { tab = it }, viewModel.name, onOpenAlbum, actions)

            else -> {
                if (state.songs.isNotEmpty()) {
                    item(key = "h_songs") { SectionHeader(stringResource(R.string.library_songs)) }
                    itemsIndexed(state.songs, key = { _, t -> t.sourceId }) { index, track ->
                        RemoteTrackRow(
                            track = track,
                            onClick = { actions.playRemote(state.songs, index, viewModel.name) },
                            onMoreClick = { actions.openRemoteMenu(track) },
                        )
                    }
                }
                if (state.albums.isNotEmpty()) {
                    item(key = "albums") {
                        SectionHeader(stringResource(R.string.library_albums))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding),
                            horizontalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
                        ) {
                            items(state.albums, key = { it.url }) { album ->
                                MediaCard(title = album.title, subtitle = null, onClick = { onOpenAlbum(album) }) {
                                    AlbumArt(album, it)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * "Álbumes": todos sus álbumes, de dos en dos (cada uno abre sus canciones). "Canciones": todas juntas, sin repetir, en
 * el orden de sus álbumes; se van sumando mientras se leen.
 */
private fun LazyListScope.artistTabs(
    state: OnlineArtistState,
    tab: Int,
    onTab: (Int) -> Unit,
    name: String,
    onOpenAlbum: (OnlineAlbum) -> Unit,
    actions: TrackActions,
) {
    val selected = if (state.albums.isEmpty()) TAB_SONGS else tab
    item(key = "tabs") {
        TabRow(selectedTabIndex = selected, containerColor = Color.Transparent) {
            Tab(
                selected = selected == TAB_ALBUMS,
                onClick = { onTab(TAB_ALBUMS) },
                enabled = state.albums.isNotEmpty(),
                text = { Text(stringResource(R.string.library_albums)) },
            )
            Tab(selected = selected == TAB_SONGS, onClick = { onTab(TAB_SONGS) }, text = { Text(stringResource(R.string.library_songs)) })
        }
    }
    if (selected == TAB_ALBUMS) {
        items(state.albums.chunked(ALBUM_COLUMNS), key = { row -> "albums_" + row.first().url }) { row ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
            ) {
                row.forEach { album ->
                    MediaCard(album.title, null, { onOpenAlbum(album) }, Modifier.weight(1f), width = null) {
                        AlbumArt(album, it)
                    }
                }
                repeat(ALBUM_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    } else {
        val songs = state.allSongs.ifEmpty { state.songs }
        if (state.loadingAll) item(key = "loading_all") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(Dimens.ScreenPadding)) }
        itemsIndexed(songs, key = { _, t -> "all_" + t.sourceId }) { index, track ->
            RemoteTrackRow(
                track = track,
                onClick = { actions.playRemote(songs, index, name) },
                onMoreClick = { actions.openRemoteMenu(track) },
            )
        }
    }
}

private const val TAB_ALBUMS = 0
private const val TAB_SONGS = 1
private const val ALBUM_COLUMNS = 2

private val ARTIST_PHOTO = 160.dp
private const val SKELETON_ROWS = 6

/** Portada de un álbum que viaja a su pantalla al abrirlo. */
@Composable
private fun AlbumArt(album: OnlineAlbum, modifier: Modifier) {
    val place = modifier.travellingCover(CoverKey.online(album.url), listOfNotNull(album.artworkUrl), MaterialTheme.shapes.small)
    Artwork(album.artworkUrl, null, place, placeholder = Icons.Rounded.Album)
}
