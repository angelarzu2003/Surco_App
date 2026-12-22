package dev.angel.sonora.feature.search

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.RemoteTrackRow
import dev.angel.sonora.core.ui.component.SkeletonTrackRow
import dev.angel.sonora.core.ui.flight.CoverKey
import dev.angel.sonora.core.ui.flight.CoverRole
import dev.angel.sonora.core.ui.flight.travellingCover
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.search.R as SearchR
import kotlinx.coroutines.launch

/** Como la pantalla de una lista en YouTube Music: portada grande que se funde con el fondo y los botones debajo. */
@Composable
fun OnlineAlbumRoute(onBack: () -> Unit, viewModel: OnlineAlbumViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val saved by viewModel.savedPlaylist.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val actions = LocalTrackActions.current
    val scope = rememberCoroutineScope()
    val messenger = LocalMessenger.current
    val resources = LocalResources.current
    LaunchedEffect(message) {
        val shown = message ?: return@LaunchedEffect
        messenger.show(
            resources.getString(
                when (shown) {
                    AlbumMessage.SAVED -> SearchR.string.online_album_saved
                    AlbumMessage.DOWNLOADING -> SearchR.string.online_album_downloading
                    AlbumMessage.FAILED -> SearchR.string.online_album_failed
                },
            ),
        )
        viewModel.onMessageShown()
    }
    val loaded = state as? OnlineAlbumState.Loaded
    val album = loaded?.detail?.album?.let { found ->
        // Lo que vino de la búsqueda gana si la página no lo trae.
        found.copy(title = found.title.ifBlank { viewModel.album.title }, artworkUrl = viewModel.album.artworkUrl ?: found.artworkUrl)
    } ?: viewModel.album
    val tracks = loaded?.detail?.tracks.orEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp)) {
        item(key = "cover") { AlbumCover(album, onBack) }
        item(key = "info") { AlbumInfo(album, tracks.size) }
        item(key = "buttons") {
            AlbumButtons(
                saved = saved != null,
                enabled = loaded != null,
                url = album.url,
                onSave = viewModel::save,
                onDownload = viewModel::download,
                onShuffle = {
                    scope.launch {
                        viewModel.savedTracks().takeIf { it.isNotEmpty() }?.let { actions.play(it, shuffle = true, from = album.title) }
                    }
                },
                onPlay = { if (tracks.isNotEmpty()) actions.playRemote(tracks, 0, album.title) },
            )
        }
        when (state) {
            OnlineAlbumState.Loading -> items(SKELETON_ROWS) { SkeletonTrackRow() }

            OnlineAlbumState.Failed -> item(key = "failed") {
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

            is OnlineAlbumState.Loaded -> itemsIndexed(tracks, key = { _, t -> t.sourceId }) { index, track ->
                RemoteTrackRow(
                    track = track,
                    onClick = { actions.playRemote(tracks, index, album.title) },
                    onMoreClick = { actions.openRemoteMenu(track) },
                )
            }
        }
    }
}

@Composable
private fun AlbumCover(album: OnlineAlbum, onBack: () -> Unit) {
    val background = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
        val cover = Modifier
            .fillMaxSize()
            .travellingCover(
                CoverKey.online(album.url),
                listOfNotNull(album.artworkUrl),
                RectangleShapeNoClip,
                role = CoverRole.VEILED_HEADER,
            )
        Artwork(album.artworkUrl, null, cover, shape = RectangleShapeNoClip, placeholder = Icons.Rounded.Album)
        // Degradado hacia el fondo: la portada se funde con la pantalla, como en YouTube Music.
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(GRADIENT_START to Color.Transparent, 1f to background)),
        )
        LiquidIconButton(
            Icons.AutoMirrored.Rounded.ArrowBack,
            stringResource(R.string.action_back),
            onClick = onBack,
            modifier = Modifier.statusBarsPadding().padding(8.dp),
        )
    }
}

@Composable
private fun AlbumInfo(album: OnlineAlbum, count: Int) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            album.title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val songs = if (count > 0) " · " + pluralStringResource(R.plurals.count_songs, count, count) else ""
        Text(
            stringResource(SearchR.string.online_album_subtitle, album.artist) + songs,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun AlbumButtons(
    saved: Boolean,
    enabled: Boolean,
    url: String,
    onSave: () -> Unit,
    onDownload: () -> Unit,
    onShuffle: () -> Unit,
    onPlay: () -> Unit,
) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledTonalIconButton(onClick = onSave, enabled = enabled && !saved, modifier = Modifier.size(ROUND_BUTTON)) {
            Icon(
                if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                stringResource(if (saved) SearchR.string.online_album_saved_label else SearchR.string.online_album_save),
            )
        }
        FilledTonalIconButton(onClick = onDownload, enabled = enabled, modifier = Modifier.size(ROUND_BUTTON)) {
            Icon(Icons.Rounded.Download, stringResource(SearchR.string.online_album_download))
        }
        FilledTonalIconButton(
            onClick = {
                val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, musicLink(url))
                context.startActivity(Intent.createChooser(share, null))
            },
            modifier = Modifier.size(ROUND_BUTTON),
        ) {
            Icon(Icons.Rounded.Share, stringResource(SearchR.string.online_album_share))
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onShuffle, enabled = enabled) {
            Icon(Icons.Rounded.Shuffle, stringResource(R.string.action_shuffle), Modifier.size(28.dp))
        }
        FilledIconButton(
            onClick = onPlay,
            enabled = enabled,
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.onBackground,
                contentColor = MaterialTheme.colorScheme.background,
            ),
            modifier = Modifier.size(PLAY_BUTTON),
        ) {
            Icon(Icons.Rounded.PlayArrow, stringResource(R.string.action_play), Modifier.size(36.dp))
        }
        Spacer(Modifier.width(0.dp))
    }
}

/** El enlace se comparte como de YouTube Music, que abre la app de música y no la de videos. */
private fun musicLink(url: String): String = url.replace("://www.youtube.com/", "://music.youtube.com/")

private val RectangleShapeNoClip = RoundedCornerShape(0.dp)
private val ROUND_BUTTON = 48.dp
private val PLAY_BUTTON = 64.dp
private const val SKELETON_ROWS = 6

/** Desde dónde la portada empieza a fundirse con el fondo. */
private const val GRADIENT_START = 0.55f
