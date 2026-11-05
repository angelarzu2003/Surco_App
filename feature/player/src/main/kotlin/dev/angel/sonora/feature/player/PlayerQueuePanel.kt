package dev.angel.sonora.feature.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.feature.player.R as PlayerR

/**
 * Línea de avance sin círculo (como YouTube Music): una línea fina que se llena hacia la derecha. Se toca o se arrastra
 * en una franja invisible más alta para que sea fácil de agarrar; mientras se arrastra se engrosa un poco.
 */
@Composable
internal fun SeekLine(
    fraction: Float,
    enabled: Boolean,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    val thickness by animateDpAsState(if (dragging) SEEK_DRAGGING else SEEK_THICKNESS, label = "seekLine")
    val color = LocalContentColor.current
    Box(
        modifier
            .fillMaxWidth()
            .height(SEEK_TOUCH)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (enabled) {
                    setProgress { value ->
                        onDrag(value)
                        onDragEnd()
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onDrag((offset.x / size.width).coerceIn(0f, 1f))
                    onDragEnd()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        onDrag((offset.x / size.width).coerceIn(0f, 1f))
                    },
                    onDragEnd = {
                        dragging = false
                        onDragEnd()
                    },
                    onDragCancel = {
                        dragging = false
                        onDragEnd()
                    },
                ) { change, _ ->
                    change.consume()
                    onDrag((change.position.x / size.width).coerceIn(0f, 1f))
                }
            }
            .drawBehind {
                val y = size.height / 2
                val stroke = thickness.toPx()
                drawLine(color.copy(alpha = TRACK_ALPHA), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
                if (fraction > 0f) drawLine(color, Offset(0f, y), Offset(size.width * fraction, y), stroke, StrokeCap.Round)
            },
    )
}

/** La rayita de abajo: tocarla abre la cola; deslizar hacia arriba en el reproductor la sube siguiendo al dedo. */
@Composable
internal fun QueueGrip(onOpen: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(PlayerR.string.player_up_next), onClick = onOpen)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(GRIP_WIDTH, GRIP_HEIGHT)
                .clip(RoundedCornerShape(GRIP_HEIGHT))
                .background(LocalContentColor.current.copy(alpha = GRIP_ALPHA)),
        )
        content()
    }
}

@Composable
internal fun QueueHeading(title: String?, modifier: Modifier = Modifier) {
    if (title == null) {
        Text(stringResource(PlayerR.string.player_up_next), style = MaterialTheme.typography.titleMedium, modifier = modifier)
        return
    }
    Column(modifier) {
        Text(
            stringResource(PlayerR.string.player_playing_from),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val SEEK_THICKNESS = 3.dp
private val SEEK_DRAGGING = 5.dp
private val SEEK_TOUCH = 24.dp
private const val TRACK_ALPHA = 0.25f
private val GRIP_WIDTH = 36.dp
private val GRIP_HEIGHT = 4.dp
private const val GRIP_ALPHA = 0.5f
