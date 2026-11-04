package dev.angel.sonora.feature.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.PlaybackProgress
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.glass.GlassWeight
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.player.R

/**
 * Mini reproductor sobre la barra inferior. Tocar o deslizar hacia arriba lo expande;
 * deslizar a los lados cambia de canción.
 */
@Composable
fun MiniPlayer(onExpand: () -> Unit, modifier: Modifier = Modifier, viewModel: PlayerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle(PlaybackProgress())
    val current = state.current ?: return
    val expandLabel = stringResource(R.string.player_expand)

    // Píldora de vidrio flotante; el progreso es una línea fina dentro de la píldora.
    Box(modifier = modifier.fillMaxWidth().liquidGlass(CircleShape, GlassWeight.Bar)) {
        Column {
            Row(
                modifier = Modifier
                    .height(Dimens.MiniPlayerHeight)
                    .clickable(onClickLabel = expandLabel, onClick = onExpand)
                    .swipeGestures(
                        onSwipeUp = onExpand,
                        onSwipeLeft = viewModel::skipNext,
                        onSwipeRight = viewModel::skipPrevious,
                    )
                    .padding(start = 8.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(current.artworkUri, null, Modifier.size(MINI_ARTWORK), shape = CircleShape)
                Spacer(Modifier.width(Dimens.ItemSpacing))
                Column(Modifier.weight(1f)) {
                    Text(current.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = artistOrUnknown(current.artist),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = viewModel::togglePlayPause) {
                    if (state.isPlaying) {
                        Icon(Icons.Rounded.Pause, stringResource(R.string.player_pause))
                    } else {
                        Icon(Icons.Rounded.PlayArrow, stringResource(R.string.player_play))
                    }
                }
                IconButton(onClick = viewModel::skipNext, enabled = state.hasNext) {
                    Icon(Icons.Rounded.SkipNext, stringResource(R.string.player_next))
                }
            }
        }
        LinearProgressIndicator(
            progress = { progress.fraction },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = PROGRESS_INSET)
                .fillMaxWidth()
                .height(2.dp),
            trackColor = Color.Transparent,
            drawStopIndicator = {},
            gapSize = 0.dp,
        )
    }
}

private val MINI_ARTWORK = 46.dp
private val PROGRESS_INSET = 28.dp

private fun Modifier.swipeGestures(onSwipeUp: () -> Unit, onSwipeLeft: () -> Unit, onSwipeRight: () -> Unit): Modifier =
    pointerInput(Unit) {
        val threshold = SWIPE_THRESHOLD.toPx()
        var total = Offset.Zero
        detectDragGestures(
            onDragStart = { total = Offset.Zero },
            onDragEnd = {
                when {
                    total.y < -threshold && -total.y > kotlin.math.abs(total.x) -> onSwipeUp()
                    total.x < -threshold -> onSwipeLeft()
                    total.x > threshold -> onSwipeRight()
                }
            },
        ) { change, drag ->
            change.consume()
            total += drag
        }
    }

private val SWIPE_THRESHOLD = 48.dp
