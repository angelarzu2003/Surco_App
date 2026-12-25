package dev.angel.sonora.feature.home.holidays

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.component.SurcoMark
import dev.angel.sonora.core.ui.component.rememberMarqueeEnabled
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Año nuevo: el logo de Surco es el centro de un fuego artificial, que estalla una vez al aparecer. */
@Composable
internal fun Fireworks(modifier: Modifier = Modifier) {
    val moving = !LocalEcoMode.current && rememberMarqueeEnabled()
    val open = remember { Animatable(if (moving) 0f else 1f) }
    LaunchedEffect(Unit) { open.animateTo(1f, tween(BURST_MS, delayMillis = WAIT_MS, easing = LinearOutSlowInEasing)) }
    Box(modifier.size(WIDTH, HEIGHT), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) { burst(center, FAR.toPx(), open.value) }
        SurcoMark(Modifier.size(MARK), color = HolidayColors.GoldLight)
    }
}

/** Un estallido de [radius] alrededor de [middle]; [open] va de 0 (apenas empieza) a 1 (abierto del todo). */
internal fun DrawScope.burst(middle: Offset, radius: Float, open: Float, alpha: Float = 1f) {
    repeat(SPARKS) { spark ->
        val angle = 2 * PI * spark / SPARKS
        val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
        // Uno largo y uno corto, para que no parezca un sol.
        val long = spark % 2 == 0
        val reach = radius * if (long) 1f else SHORT
        val tip = radius * CORE + (reach - radius * CORE) * open
        val tail = radius * CORE + (tip - radius * CORE) * TAIL
        val color = COLORS[spark % COLORS.size]
        drawLine(
            color = color,
            start = middle + direction * tail,
            end = middle + direction * tip,
            strokeWidth = radius * THICKNESS,
            cap = StrokeCap.Round,
            alpha = alpha * open,
        )
        if (long) drawCircle(color, radius * DOT, middle + direction * (tip + radius * DOT_GAP * open), alpha * open)
    }
}

private val CORAL = Color(0xFFFF8A7A)
private val SKY = Color(0xFF9CC4FF)
private val COLORS = listOf(HolidayColors.Gold, CORAL, HolidayColors.GoldLight, SKY)
private val WIDTH = 76.dp
private val HEIGHT = 108.dp
private val MARK = 40.dp
private val FAR = 39.dp
private const val SPARKS = 16
private const val SHORT = 0.82f
private const val CORE = 0.56f
private const val TAIL = 0.35f
private const val THICKNESS = 0.05f
private const val DOT = 0.05f
private const val DOT_GAP = 0.12f
private const val WAIT_MS = 350
private const val BURST_MS = 1_100
