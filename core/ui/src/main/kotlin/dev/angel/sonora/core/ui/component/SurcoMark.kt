package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * El logo "01 Surco" dibujado (el mismo del ícono, `ic_launcher_foreground`): tres surcos abiertos hacia abajo a la
 * derecha y el punto naranja. Los surcos toman el color del texto, así combina con el tema claro y el oscuro.
 * Es decorativo: no se anuncia con TalkBack (el nombre ya va escrito al lado).
 */
@Composable
fun SurcoMark(modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    Canvas(modifier) {
        drawSurcoGrooves(center, size.minDimension / LOGO_SIZE) { color }
    }
}

/**
 * Los tres surcos del logo y su punto naranja, alrededor de [center]. [unit]: cuántos px mide cada una de las 47 partes
 * del logo; [color]: el de cada surco, de afuera hacia adentro.
 */
fun DrawScope.drawSurcoGrooves(center: Offset, unit: Float, strokeWidth: Float = STROKE, color: (Int) -> Color) {
    val stroke = Stroke(width = strokeWidth * unit, cap = StrokeCap.Round)
    GROOVES.forEachIndexed { index, (radius, start, sweep) ->
        val r = radius * unit
        drawArc(
            color = color(index),
            startAngle = start,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(center.x - r, center.y - r),
            size = Size(r * 2, r * 2),
            style = stroke,
        )
    }
    drawCircle(SurcoOrange, radius = DOT * unit, center = center)
}

/** El surco de afuera del logo como aro de avance: [progress] (0–1) recorre su misma abertura. */
fun DrawScope.drawSurcoProgress(progress: Float, strokeWidth: Float, track: Color, color: Color) {
    val (_, start, sweep) = GROOVES.first()
    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
    val topLeft = Offset(strokeWidth / 2, strokeWidth / 2)
    val arc = Size(size.width - strokeWidth, size.height - strokeWidth)
    drawArc(track, start, sweep, useCenter = false, topLeft, arc, style = stroke)
    if (progress > 0f) drawArc(color, start, sweep * progress.coerceAtMost(1f), useCenter = false, topLeft, arc, style = stroke)
}

/** "Surco" con el logo a la izquierda, en una sola línea: el título de Inicio. */
@Composable
fun SurcoTitle(text: String, modifier: Modifier = Modifier, markSize: Dp = 24.dp) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SurcoMark(Modifier.size(markSize))
        Text(text = text, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
    }
}

/** Naranja del punto del logo (#FF5A1F, del PDF de logos). */
val SurcoOrange = Color(0xFFFF5A1F)

// Medidas del ícono (lienzo de 108 con el logo en un cuadro de 47 alrededor del centro): radio, inicio y recorrido
// de cada surco en grados (0° = las 3 en punto, sentido del reloj).
private const val LOGO_SIZE = 47f
private const val STROKE = 4f
private const val DOT = 2.44f
private val GROOVES = listOf(
    Triple(21.5f, 28f, 305f),
    Triple(15.1f, 53f, 304f),
    Triple(8.54f, 81f, 297f),
)
