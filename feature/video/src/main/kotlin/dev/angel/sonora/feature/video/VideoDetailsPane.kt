package dev.angel.sonora.feature.video

import android.icu.text.CompactDecimalFormat
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SecondaryButton
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonLines
import dev.angel.sonora.core.ui.component.skeleton
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.theme.Dimens
import androidx.compose.ui.platform.LocalLocale

/** Debajo del video: título, canal, calidad, descripción y videos relacionados. */
@Composable
internal fun VideoDetailsPane(
    state: VideoUiState,
    qualityLabel: String?,
    onQuality: (() -> Unit)?,
    onRetry: () -> Unit,
    onOpen: (String) -> Unit,
    onSearch: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val details = state.details
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "header") {
            Column(Modifier.padding(Dimens.ScreenPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    state.failed -> {
                        Text(stringResource(R.string.videos_failed), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.videos_failed_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        PrimaryButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                    }

                    details == null -> SkeletonLines(lines = 3)

                    else -> {
                        Text(details.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            joinSubtitle(details.channel, details.views?.let { viewsText(it) }),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onQuality != null && qualityLabel != null) {
                        SecondaryButton(onClick = onQuality) {
                            Icon(Icons.Rounded.Tune, contentDescription = null)
                            Text(qualityLabel, Modifier.padding(start = 8.dp))
                        }
                    }
                    SecondaryButton(onClick = onSearch) {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                        Text(stringResource(R.string.videos_search_other), Modifier.padding(start = 8.dp))
                    }
                    state.opened?.let { id ->
                        SecondaryButton(onClick = { uriHandler.openUri("https://www.youtube.com/watch?v=$id") }) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                            Text(stringResource(R.string.videos_open_youtube), Modifier.padding(start = 8.dp))
                        }
                    }
                }
                details?.description?.takeIf { it.isNotBlank() }?.let { Description(it) }
            }
        }
        if (details != null && details.related.isNotEmpty()) {
            item(key = "related") { SectionHeader(stringResource(R.string.videos_related)) }
            items(details.related, key = { "r_${it.id}" }) { video -> VideoRow(video, onClick = { onOpen(video.id) }) }
        }
        item(key = "end") { Box(Modifier.navigationBarsPadding()) }
    }
}

/** Tres líneas; al tocarla se abre completa. */
@Composable
private fun Description(text: String) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_LINES,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { expanded = !expanded }
            .padding(12.dp)
            .animateContentSize(),
    )
}

/** Miniatura 16:9 con la duración, título, canal y vistas. */
@Composable
internal fun VideoRow(video: VideoResult, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(THUMB_WIDTH).aspectRatio(THUMB_RATIO)) {
            Artwork(
                video.thumbnailUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(12.dp),
                placeholder = Icons.Rounded.OndemandVideo,
            )
            val badge = if (video.isLive) {
                stringResource(R.string.videos_live)
            } else {
                video.durationMs.takeIf { it > 0 }?.let(::formatDuration)
            }
            badge?.let {
                Text(
                    it,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(if (video.isLive) LIVE_RED else Color.Black.copy(alpha = BADGE_ALPHA), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                joinSubtitle(video.channel, video.views?.let { viewsText(it) }, video.uploaded),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Mientras busca: filas con la forma de los resultados. */
@Composable
internal fun SkeletonVideoList() {
    Column {
        repeat(SKELETON_ROWS) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.width(THUMB_WIDTH).aspectRatio(THUMB_RATIO).skeleton(RoundedCornerShape(12.dp)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(SKELETON_TITLE).height(14.dp).skeleton())
                    Box(Modifier.fillMaxWidth(SKELETON_SUBTITLE).height(12.dp).skeleton())
                }
            }
        }
    }
}

/** "1,2 M de vistas". */
@Composable
private fun viewsText(views: Long): String {
    val format = CompactDecimalFormat.getInstance(LocalLocale.current.platformLocale, CompactDecimalFormat.CompactStyle.SHORT)
    val compact = format.format(views)
    return stringResource(R.string.videos_views, compact)
}

private val THUMB_WIDTH = 160.dp
private const val THUMB_RATIO = 16f / 9f
private const val COLLAPSED_LINES = 3
private const val BADGE_ALPHA = 0.75f
private const val SKELETON_ROWS = 6
private const val SKELETON_TITLE = 0.9f
private const val SKELETON_SUBTITLE = 0.5f
private val LIVE_RED = Color(0xFFCC0000)
