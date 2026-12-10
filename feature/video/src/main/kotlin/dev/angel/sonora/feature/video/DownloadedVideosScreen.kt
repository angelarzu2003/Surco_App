package dev.angel.sonora.feature.video

import android.content.Context
import android.os.Build
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.angel.sonora.core.domain.model.DownloadedVideo
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.format.formatGigabytes
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.video.R as VideoR
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** "Videos descargados": se ven sin internet dentro de la app. */
@Composable
internal fun DownloadedVideosScreen(
    videos: List<DownloadedVideo>?,
    onOpen: (DownloadedVideo) -> Unit,
    onDelete: (DownloadedVideo) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SonoraTopBar(
            title = { TopBarTitle(stringResource(VideoR.string.videos_downloaded), fontWeight = FontWeight.SemiBold) },
            navigationIcon = {
                LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
            },
        )
        when {
            videos == null -> SkeletonVideoList()

            videos.isEmpty() -> EmptyState(
                icon = Icons.Rounded.VideoLibrary,
                title = stringResource(VideoR.string.videos_downloaded_empty),
                message = stringResource(VideoR.string.videos_downloaded_empty_desc),
            )

            else -> DownloadedVideoList(videos, onOpen, onDelete)
        }
    }
}

@Composable
internal fun DownloadedVideoList(
    videos: List<DownloadedVideo>,
    onOpen: (DownloadedVideo) -> Unit,
    onDelete: (DownloadedVideo) -> Unit,
    modifier: Modifier = Modifier,
) {
    var asking by remember { mutableStateOf<DownloadedVideo?>(null) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        items(videos, key = { it.uri }) { video -> DownloadedRow(video, { onOpen(video) }, { asking = video }) }
        item { Box(Modifier.navigationBarsPadding()) }
    }
    asking?.let { video ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(stringResource(VideoR.string.videos_downloaded_delete)) },
            text = { Text(stringResource(VideoR.string.videos_downloaded_delete_desc, video.title)) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(video)
                    asking = null
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun DownloadedRow(video: DownloadedVideo, onOpen: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val thumbnail by produceState<ImageBitmap?>(null, video.uri) { value = thumbnail(context, video.uri) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = Dimens.ScreenPadding, top = 8.dp, bottom = 8.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(THUMB_WIDTH)
                .aspectRatio(THUMB_RATIO)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            thumbnail?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                ?: Icon(Icons.Rounded.OndemandVideo, contentDescription = null)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                joinSubtitle(video.durationMs.takeIf { it > 0 }?.let(::formatDuration), formatGigabytes(video.sizeBytes)).orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, stringResource(VideoR.string.videos_downloaded_delete)) }
    }
}

/** La miniatura que hace Android; en 9 o menos, o si falla, queda el ícono. */
private suspend fun thumbnail(context: Context, uri: String): ImageBitmap? = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext null
    try {
        context.contentResolver.loadThumbnail(uri.toUri(), Size(THUMB_PX, THUMB_PX), null).asImageBitmap()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

private val THUMB_WIDTH = 140.dp
private const val THUMB_RATIO = 16f / 9f
private const val THUMB_PX = 480
