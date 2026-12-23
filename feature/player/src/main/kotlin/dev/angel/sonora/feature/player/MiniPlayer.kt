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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.PlaybackProgress
import dev.angel.sonora.core.ui.actions.withTouch
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.rememberMarqueeEnabled
import dev.angel.sonora.core.ui.component.titleMarquee
import dev.angel.sonora.core.ui.flight.LocalArtworkFlight
import dev.angel.sonora.core.ui.flight.flightSpot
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
fun MiniPlayer(
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = hiltViewModel(),
    sheet: PlayerSheetState? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle(PlaybackProgress())
    val current = state.current ?: return
    val expandLabel = stringResource(R.string.player_expand)
    val flight = LocalArtworkFlight.current
    val corner = with(LocalDensity.current) { (MINI_ARTWORK / 2).toPx() }
    val spot = Modifier.size(MINI_ARTWORK).then(if (flight == null) Modifier else Modifier.flightSpot(corner) { flight.mini = it })
    val hidden by remember(flight) { derivedStateOf { flight?.miniHidden == true } }
    if (hidden) {
        // La canción está en la tarjeta de Inicio: aquí solo se guarda el lugar (no se ve, no se toca ni se anuncia).
        Box(modifier.fillMaxWidth().height(Dimens.MiniPlayerHeight).padding(start = ARTWORK_INSET), Alignment.CenterStart) { Box(spot) }
        return
    }

    val playPause = withTouch(action = viewModel::togglePlayPause)
    val next = withTouch(action = viewModel::skipNext)
    val previous = withTouch(action = viewModel::skipPrevious)
    // Píldora de vidrio flotante; el progreso es una línea fina dentro de la píldora.
    val docked = if (flight == null) Modifier else Modifier.graphicsLayer { alpha = flight.dock.value.coerceIn(0f, 1f) }
    Box(modifier = modifier.then(docked).fillMaxWidth().liquidGlass(CircleShape, GlassWeight.Bar)) {
        Column {
            Row(
                modifier = Modifier
                    .height(Dimens.MiniPlayerHeight)
                    .clickable(onClickLabel = expandLabel, onClick = onExpand)
                    .swipeGestures(
                        sheet = sheet,
                        onSwipeUp = onExpand,
                        onSwipeLeft = next,
                        onSwipeRight = previous,
                    )
                    .padding(start = ARTWORK_INSET, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(current.artworkUri, null, spot.graphicsLayer { alpha = flight?.miniAlpha ?: 1f }, shape = CircleShape)
                Spacer(Modifier.width(Dimens.ItemSpacing))
                SongText(current.title, artistOrUnknown(current.artist), Modifier.weight(1f))
                Box(contentAlignment = Alignment.Center) {
                    IconButton(onClick = playPause) {
                        if (state.showsPause) {
                            Icon(Icons.Rounded.Pause, stringResource(R.string.player_pause))
                        } else {
                            Icon(Icons.Rounded.PlayArrow, stringResource(R.string.player_play))
                        }
                    }
                    LoadingRing(state.isLoading, Modifier.size(MINI_RING))
                }
                IconButton(onClick = next, enabled = state.hasNext) {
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

/**
 * Título y artista. La barra mide siempre lo mismo (las pantallas le dejan ese lugar abajo), así que con la letra del
 * teléfono muy grande el artista salía cortado: aquí crece solo hasta [MAX_FONT_SCALE].
 */
@Composable
private fun SongText(title: String, artist: String, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_FONT_SCALE))) {
        Column(modifier) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.titleMarquee(rememberMarqueeEnabled()),
            )
            Text(
                artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val MAX_FONT_SCALE = 1.3f
private val MINI_ARTWORK = 46.dp
private val ARTWORK_INSET = 8.dp
private val MINI_RING = 38.dp
private val PROGRESS_INSET = 28.dp

/**
 * Arrastre vertical: con [sheet], el reproductor sigue al dedo desde el primer píxel y al soltar termina solo
 * (con la velocidad del gesto). Arrastre horizontal: cambia de canción.
 */
private fun Modifier.swipeGestures(
    sheet: PlayerSheetState?,
    onSwipeUp: () -> Unit,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
): Modifier = pointerInput(sheet) {
    val threshold = SWIPE_THRESHOLD.toPx()
    var total = Offset.Zero
    var vertical: Boolean? = null
    val tracker = VelocityTracker()
    fun finish(cancelled: Boolean) {
        when {
            vertical == true && sheet != null -> sheet.settle(if (cancelled) 0f else tracker.calculateVelocity().y)
            cancelled -> Unit
            total.y < -threshold && -total.y > kotlin.math.abs(total.x) -> onSwipeUp()
            total.x < -threshold -> onSwipeLeft()
            total.x > threshold -> onSwipeRight()
        }
    }
    detectDragGestures(
        onDragStart = {
            total = Offset.Zero
            vertical = null
            tracker.resetTracking()
        },
        onDragEnd = { finish(cancelled = false) },
        onDragCancel = { finish(cancelled = true) },
    ) { change, drag ->
        change.consume()
        tracker.addPosition(change.uptimeMillis, change.position)
        total += drag
        if (vertical == null) vertical = kotlin.math.abs(drag.y) > kotlin.math.abs(drag.x)
        if (vertical == true) sheet?.dragBy(drag.y)
    }
}

private val SWIPE_THRESHOLD = 48.dp
