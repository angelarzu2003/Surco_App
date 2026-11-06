package dev.angel.sonora.core.ui.glass

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Para listas que pasan por debajo de [SonoraTopBar]: en vez de cortarse en seco bajo el encabezado (se notaba un
 * rectángulo con su línea), el contenido se desvanece poco a poco al acercarse. No pinta ningún color encima, así que
 * respeta el fondo ambiental y los temas. [topBarHeight] es el alto del encabezado (con la barra de estado); la lista
 * debe llevarlo como `contentPadding` arriba para empezar visible debajo de él.
 */
fun Modifier.fadeUnderTopBar(topBarHeight: Dp, fade: Dp = 40.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val solidFrom = (topBarHeight + fade).toPx()
        // Invisible bajo los botones, aparece en una franja suave justo debajo del encabezado.
        val clearUntil = (topBarHeight - fade / 2).toPx().coerceAtLeast(0f)
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.Transparent,
                    clearUntil / size.height to Color.Transparent,
                    solidFrom / size.height to Color.Black,
                    1f to Color.Black,
                ),
            ),
            blendMode = BlendMode.DstIn,
        )
    }
