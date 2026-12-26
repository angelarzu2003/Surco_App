package dev.angel.sonora.feature.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import kotlin.math.roundToInt

/**
 * La onda de "Calidad de audio": la misma siempre, dibujada con más barras y más finas cuanto mejor es la calidad.
 * Crece una vez al abrir el cuadro (en Modo Eco sale ya quieta).
 */
@Composable
internal fun QualityWave(level: QualityLevel, brush: Brush, modifier: Modifier = Modifier) {
    val eco = LocalEcoMode.current
    val grown = remember { Animatable(if (eco) 1f else 0f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, tween(GROW_MS, easing = FastOutSlowInEasing)) }
    val heights = remember(level) { waveHeights(waveBars(level)) }
    QualityBars(heights, brush, modifier.size(width = 157.dp, height = 50.dp)) { grown.value }
}

/** Barras redondeadas y centradas; con [grown] de 0 a 1 crecen de izquierda a derecha. */
@Composable
internal fun QualityBars(heights: List<Float>, brush: Brush, modifier: Modifier = Modifier, grown: () -> Float = { 1f }) {
    Spacer(
        modifier.drawBehind {
            val step = size.width / heights.size
            val width = step * BAR_SHARE
            val reached = grown() * (heights.size + GROWING_BARS)
            heights.forEachIndexed { index, share ->
                val own = ((reached - index) / GROWING_BARS).coerceIn(0f, 1f)
                val height = (size.height * share * own).coerceAtLeast(width)
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(step * index + (step - width) / 2, (size.height - height) / 2),
                    size = Size(width, height),
                    cornerRadius = CornerRadius(width / 2),
                )
            }
        },
    )
}

internal fun waveBars(level: QualityLevel): Int = BARS[level] ?: BARS.getValue(QualityLevel.LOW)

/** La onda completa vista con [bars] barras (de 0 a 1): con pocas se pierden sus detalles, como al comprimir. */
internal fun waveHeights(bars: Int): List<Float> =
    List(bars) { WAVE[(it * WAVE.lastIndex / (bars - 1f)).roundToInt()] / WAVE.max().toFloat() }

private val BARS = mapOf(
    QualityLevel.HI_RES to 23,
    QualityLevel.LOSSLESS to 19,
    QualityLevel.HIGH to 15,
    QualityLevel.STANDARD to 11,
    QualityLevel.LOW to 7,
)
private val WAVE = listOf(18, 30, 46, 70, 96, 60, 84, 122, 150, 108, 74, 50, 38, 58, 92, 130, 112, 78, 100, 64, 42, 30, 18)
private const val GROW_MS = 700

/** Cuántas barras van creciendo a la vez. */
private const val GROWING_BARS = 6
private const val BAR_SHARE = 0.54f
