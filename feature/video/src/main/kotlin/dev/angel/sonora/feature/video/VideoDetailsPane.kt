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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonLines
import dev.angel.sonora.core.ui.component.skeleton
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.video.R as VideoR

/** Sin YouTube ni navegador no hay con qué abrirlo, y Compose lo lanza como error: que no cierre la app. */
private fun UriHandler.openYouTube(id: String) {
    try {
        openUri("https://www.youtube.com/watch?v=$id")
    } catch (_: IllegalArgumentException) {
        // No hay nada que abrir.
    }
}

/** Debajo del video: título, canal, botones, descripción, capítulos y videos relacionados. */
@Composable
internal fun VideoDetailsPane(state: VideoUiState, actions: DetailsActions) {
    val details = state.details
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "header") {
            Column(Modifier.padding(Dimens.ScreenPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    state.failed -> {
                        val title = if (state.paused) VideoR.string.videos_paused else VideoR.string.videos_failed
                        val why = if (state.paused) VideoR.string.videos_paused_desc else VideoR.string.videos_failed_desc
                        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(why),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        PrimaryButton(onClick = actions.onRetry) { Text(stringResource(R.string.action_retry)) }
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
            }
        }
        item(key = "actions") { ActionsRow(state, actions) }
        details?.description?.takeIf { it.isNotBlank() }?.let { text ->
            item(key = "description") { Box(Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 12.dp)) { Description(text) } }
        }
        if (details != null && details.chapters.isNotEmpty()) {
            item(key = "chapters") { SectionHeader(stringResource(VideoR.string.videos_chapters)) }
            items(details.chapters, key = { "c_${it.startMs}" }) { chapter ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { actions.onSeek(chapter.startMs) }
                        .padding(horizontal = Dimens.ScreenPadding, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        formatDuration(chapter.startMs),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(chapter.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                }
            }
        }
        if (details != null && details.related.isNotEmpty()) {
            item(key = "related") { SectionHeader(stringResource(VideoR.string.videos_related)) }
            items(details.related, key = { "r_${it.id}" }) { video -> VideoRow(video, onClick = { actions.onOpen(video.id) }) }
        }
        item(key = "end") { Box(Modifier.navigationBarsPadding()) }
    }
}

/**
 * Los botones del video, grandes y con su nombre: primero los de siempre (solo audio, descargar, calidad y ventana flotante) y,
 * al deslizar, "Desde el inicio" (si se siguió donde se quedó), transmitir y YouTube. Solo salen los que sirven: de uno
 * descargado, los dos primeros que no dependen de YouTube; de uno que no cargó, abrirlo en YouTube.
 */
@Composable
internal fun ActionsRow(state: VideoUiState, actions: DetailsActions, modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    Row(
        // De orilla a orilla: el que queda a medias dice que hay más.
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ACTIONS_EDGE),
    ) {
        val audioOnly = stringResource(VideoR.string.videos_audio_only)
        if (!state.failed) ActionButton(Icons.Rounded.Headphones, audioOnly, actions.onAudioOnly, on = state.audioOnly)
        if (state.details?.streams?.isNotEmpty() == true) {
            ActionButton(Icons.Rounded.Download, stringResource(VideoR.string.videos_download), actions.onDownload)
        }
        if (actions.onQuality != null && actions.qualityLabel != null) {
            ActionButton(Icons.Rounded.Tune, actions.qualityLabel, actions.onQuality)
        }
        if (!state.failed) {
            ActionButton(Icons.Rounded.PictureInPictureAlt, stringResource(VideoR.string.videos_floating), actions.onFloatingWindow)
        }
        if (state.resumedFromMs != null) {
            ActionButton(Icons.Rounded.Replay, stringResource(VideoR.string.videos_from_start), onClick = { actions.onSeek(0) })
        }
        val cast = stringResource(if (actions.casting) VideoR.string.videos_casting else VideoR.string.videos_cast)
        if (state.details != null) ActionButton(Icons.Rounded.Cast, cast, actions.onCast, on = actions.casting)
        state.opened?.takeIf { state.downloaded == null }?.let { id ->
            ActionButton(
                Icons.AutoMirrored.Rounded.OpenInNew,
                stringResource(VideoR.string.videos_open_youtube),
                onClick = { uriHandler.openYouTube(id) },
            )
        }
    }
}

/** [on]: encendido (Solo audio, transmitiendo). */
@Composable
private fun ActionButton(icon: ImageVector, label: String, onClick: () -> Unit, on: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(ACTION_WIDTH)
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (on) selected = true }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(ACTION_CIRCLE).clip(CircleShape).background(if (on) colors.primary else colors.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = if (on) colors.onPrimary else colors.onSurface)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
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

/** La miniatura 16:9 con la duración (o "EN VIVO") y, si se dejó a medias, la barrita de cuánto se vio. */
@Composable
internal fun VideoThumbnail(
    video: VideoResult,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    progress: Float? = null,
) {
    Box(modifier.aspectRatio(THUMB_RATIO)) {
        Artwork(
            video.thumbnailUrl,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            shape = shape,
            placeholder = Icons.Rounded.OndemandVideo,
        )
        val badge = if (video.isLive) {
            stringResource(VideoR.string.videos_live)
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
        progress?.takeIf { it > 0f }?.let { watched ->
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = BADGE_ALPHA)),
            ) {
                Box(Modifier.fillMaxWidth(watched).height(3.dp).background(LIVE_RED))
            }
        }
    }
}

/** Miniatura, título, canal y vistas. */
@Composable
internal fun VideoRow(
    video: VideoResult,
    onClick: () -> Unit,
    /** Cuánto se vio (barrita roja bajo la miniatura, como en YouTube). */
    progress: Float? = null,
    /** Una línea de color bajo el título ("Sigue donde ibas · 2:10"). */
    note: String? = null,
    /** Quitar del historial. */
    onRemove: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VideoThumbnail(video, Modifier.width(THUMB_WIDTH), progress = progress)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            Text(
                joinSubtitle(video.channel, video.views?.let { viewsText(it) }, video.uploaded),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        onRemove?.let {
            IconButton(onClick = it) { Icon(Icons.Rounded.Close, stringResource(VideoR.string.videos_history_remove)) }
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
internal fun viewsText(views: Long): String {
    val format = CompactDecimalFormat.getInstance(LocalLocale.current.platformLocale, CompactDecimalFormat.CompactStyle.SHORT)
    val compact = format.format(views)
    return stringResource(VideoR.string.videos_views, compact)
}

private val THUMB_WIDTH = 160.dp
private const val THUMB_RATIO = 16f / 9f
private const val COLLAPSED_LINES = 3
private val ACTIONS_EDGE = 6.dp
private val ACTION_WIDTH = 88.dp
private val ACTION_CIRCLE = 56.dp
private const val BADGE_ALPHA = 0.75f
private const val SKELETON_ROWS = 6
private const val SKELETON_TITLE = 0.9f
private const val SKELETON_SUBTITLE = 0.5f
private val LIVE_RED = Color(0xFFCC0000)
