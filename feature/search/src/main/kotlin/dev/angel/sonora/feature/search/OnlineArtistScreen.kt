package dev.angel.sonora.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.MediaCard
import dev.angel.sonora.core.ui.component.RemoteTrackRow
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonTrackRow
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.search.R as SearchR

@Composable
fun OnlineArtistRoute(onBack: () -> Unit, onOpenAlbum: (OnlineAlbum) -> Unit, viewModel: OnlineArtistViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = LocalTrackActions.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp)) {
        item(key = "header") {
            Column(Modifier.fillMaxWidth().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(8.dp)) {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                }
                Artwork(viewModel.artworkUrl, null, Modifier.size(ARTIST_PHOTO), shape = CircleShape, placeholder = Icons.Rounded.Person)
                Text(
                    viewModel.name,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 12.dp),
                )
                if (state.songs.isNotEmpty()) {
                    Button(onClick = { actions.playRemote(state.songs, 0, viewModel.name) }) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Text(stringResource(R.string.action_play), Modifier.padding(start = 6.dp))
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
                                    Artwork(album.artworkUrl, null, it, placeholder = Icons.Rounded.Album)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val ARTIST_PHOTO = 160.dp
private const val SKELETON_ROWS = 6
