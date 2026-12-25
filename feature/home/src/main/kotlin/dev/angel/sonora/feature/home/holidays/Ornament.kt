package dev.angel.sonora.feature.home.holidays

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.component.SurcoMark
import dev.angel.sonora.core.ui.component.rememberMarqueeEnabled
import dev.angel.sonora.core.ui.performance.LocalEcoMode

/** Navidad: el logo de Surco es la esfera del árbol. Cuelga del borde de la tarjeta y se mece una vez al aparecer. */
@Composable
internal fun Ornament(modifier: Modifier = Modifier) {
    val moving = !LocalEcoMode.current && rememberMarqueeEnabled()
    val swing = remember { Animatable(if (moving) SWING_DEGREES else 0f) }
    LaunchedEffect(Unit) { swing.animateTo(0f, spring(dampingRatio = SWING_DAMPING, stiffness = SWING_STIFFNESS)) }
    Box(
        modifier
            .size(BALL, THREAD + CAP + BALL)
            .graphicsLayer {
                rotationZ = swing.value
                transformOrigin = HOOK
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            val thread = THREAD.toPx()
            val cap = Size(CAP_WIDTH.toPx(), CAP.toPx() + CAP.toPx() / 2)
            val ball = BALL.toPx() / 2
            val middle = Offset(center.x, thread + CAP.toPx() + ball)
            drawLine(HolidayColors.Gold, Offset(center.x, 0f), Offset(center.x, thread), strokeWidth = 1.dp.toPx())
            drawRoundRect(HolidayColors.Gold, Offset(center.x - cap.width / 2, thread), cap, CornerRadius(2.dp.toPx()))
            val light = Offset(middle.x - ball * LIGHT, middle.y - ball * LIGHT)
            drawCircle(Brush.radialGradient(listOf(RED_LIGHT, RED, RED_DEEP), light, ball * SHADE), ball, middle)
        }
        SurcoMark(Modifier.align(Alignment.BottomCenter).offset(y = -(BALL - MARK) / 2).size(MARK), color = HolidayColors.GoldLight)
    }
}

private val RED_LIGHT = Color(0xFFF2685E)
private val RED = Color(0xFFC42B33)
private val RED_DEEP = Color(0xFF7A0F1E)
private val BALL = 76.dp
private val MARK = 46.dp
private val THREAD = 26.dp
private val CAP = 6.dp
private val CAP_WIDTH = 16.dp

/** Se mece desde el borde de la tarjeta, no desde su centro. */
private val HOOK = TransformOrigin(0.5f, 0f)

/** De dónde le da la luz (en radios, hacia arriba a la izquierda) y hasta dónde llega. */
private const val LIGHT = 0.35f
private const val SHADE = 1.7f
private const val SWING_DEGREES = 16f
private const val SWING_DAMPING = 0.12f
private const val SWING_STIFFNESS = 14f
