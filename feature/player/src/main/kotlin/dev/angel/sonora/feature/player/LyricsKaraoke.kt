package dev.angel.sonora.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.angel.sonora.core.domain.model.PlaybackProgress
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

/** [everyFrame]: para el resaltado que corre dentro de cada palabra; si no, diez veces por segundo bastan. */
@Composable
internal fun rememberSongPosition(progress: Flow<PlaybackProgress>, playing: Boolean, speed: Float, everyFrame: Boolean): LongState {
    val clock = remember { SongClock() }
    val shown = remember { mutableLongStateOf(0L) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(progress, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            progress.collect {
                val now = System.nanoTime()
                clock.sync(it.positionMs, now)
                shown.longValue = clock.at(now)
            }
        }
    }
    LaunchedEffect(playing, speed, everyFrame, lifecycle) {
        clock.run(playing, speed, System.nanoTime())
        if (!playing) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                if (everyFrame) withFrameNanos { } else delay(TICK_MS)
                shown.longValue = clock.at(System.nanoTime())
            }
        }
    }
    return shown
}

/**
 * Deja a plena luz lo ya cantado y tenue lo que falta, con un borde suave que avanza sobre las letras. Lee [sung] solo al
 * dibujar: mover el resaltado no recompone ni vuelve a medir el texto.
 */
internal fun Modifier.sungHighlight(layout: () -> TextLayoutResult?, sung: () -> Float): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        layout()?.let { dimUnsung(it, sung()) }
    }

private fun DrawScope.dimUnsung(layout: TextLayoutResult, sung: Float) {
    for (line in 0 until layout.lineCount) {
        val start = layout.getLineStart(line)
        val end = layout.getLineEnd(line, visibleEnd = true)
        val area = Rect(0f, layout.getLineTop(line), size.width, layout.getLineBottom(line))
        if (sung <= start) {
            drawRect(Unsung, area.topLeft, area.size, blendMode = BlendMode.DstIn)
        } else if (sung < end) {
            drawRect(softEdge(layout, line, layout.edgeAt(sung, line, end)), area.topLeft, area.size, blendMode = BlendMode.DstIn)
        }
    }
}

/** De lo cantado a lo que falta, alrededor de [x]. */
private fun DrawScope.softEdge(layout: TextLayoutResult, line: Int, x: Float): Brush {
    val half = SOFT_EDGE.toPx() / 2
    val rtl = layout.getParagraphDirection(layout.getLineStart(line)) == ResolvedTextDirection.Rtl
    val (left, right) = if (rtl) Unsung to Color.Black else Color.Black to Unsung
    return Brush.horizontalGradient(0f to left, 1f to right, startX = x - half, endX = x + half)
}

/** La x hasta donde se ha cantado, también a media letra. */
private fun TextLayoutResult.edgeAt(sung: Float, line: Int, lineEnd: Int): Float {
    val char = sung.toInt()
    val from = getHorizontalPosition(char, usePrimaryDirection = true)
    val rtl = getParagraphDirection(getLineStart(line)) == ResolvedTextDirection.Rtl
    // Al final del renglón, la posición de la letra siguiente ya es la del renglón de abajo.
    val to = when {
        char + 1 < lineEnd -> getHorizontalPosition(char + 1, usePrimaryDirection = true)
        rtl -> getLineLeft(line)
        else -> getLineRight(line)
    }
    return from + (to - from) * (sung - char)
}

/** Cuánto se ve lo que todavía no se canta. */
internal const val UPCOMING_ALPHA = 0.45f

private val Unsung = Color.Black.copy(alpha = UPCOMING_ALPHA)
private val SOFT_EDGE = 14.dp
private const val TICK_MS = 100L
