package dev.angel.sonora.feature.downloads

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.ui.format.qualityLevelLabel
import dev.angel.sonora.feature.downloads.R as DownloadsR

/** Cuántas canciones hay de cada calidad: una barra partida, de la mejor a la peor, y debajo los nombres con su cantidad. */
@Composable
internal fun QualityLevels(levels: Map<QualityLevel, Int>, modifier: Modifier = Modifier) {
    // Las cinco de siempre aunque no haya ninguna; "Sin datos" solo si hay.
    val shown = QualityLevel.entries.filter { it != QualityLevel.UNKNOWN || (levels[it] ?: 0) > 0 }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LevelsBar(shown.map { (levels[it] ?: 0) to levelColor(it) })
        shown.chunked(LEGEND_COLUMNS).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                row.forEach { level -> LegendItem(level, levels[level] ?: 0, Modifier.weight(1f)) }
                if (row.size < LEGEND_COLUMNS) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Sin descripción: los nombres y las cantidades se leen debajo. */
@Composable
private fun LevelsBar(parts: List<Pair<Int, Color>>) {
    Canvas(Modifier.fillMaxWidth().height(BAR_HEIGHT)) {
        val gap = BAR_GAP.toPx()
        val widths = partWidths(parts.map { it.first }, size.width, gap, MIN_PART.toPx())
        var left = 0f
        parts.zip(widths).forEach { (part, width) ->
            if (width <= 0f) return@forEach
            drawRoundRect(part.second, Offset(left, 0f), Size(width, size.height), CornerRadius(PART_CORNER.toPx()))
            left += width + gap
        }
    }
}

/** El ancho de cada parte según su cantidad, sin que ninguna quede tan delgada que no se vea ([min]). */
internal fun partWidths(counts: List<Int>, width: Float, gap: Float, min: Float): List<Float> {
    val total = counts.sum()
    if (total == 0) return counts.map { 0f }
    val free = width - gap * (counts.count { it > 0 } - 1)
    val thin = counts.filter { it > 0 && it * free / total < min }
    val rest = (total - thin.sum()).coerceAtLeast(1)
    return counts.map { count ->
        when {
            count == 0 -> 0f
            count * free / total < min -> min
            else -> count * (free - min * thin.size) / rest
        }
    }
}

@Composable
private fun LegendItem(level: QualityLevel, count: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(LEGEND_DOT).background(levelColor(level), CircleShape))
        Text(
            qualityLevelLabel(level) ?: stringResource(DownloadsR.string.improve_level_unknown),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Text(count.toString(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Del acento (lo mejor) al gris, con los colores del tema elegido. Con las mezclas exactas, dos partes vecinas se distinguen
 * también con daltonismo, en claro y en oscuro (comprobado con el validador de paletas, 25/12/2026).
 */
@Composable
internal fun levelColor(level: QualityLevel): Color {
    val colors = MaterialTheme.colorScheme
    return when (level) {
        QualityLevel.HI_RES -> colors.primary
        QualityLevel.LOSSLESS -> lerp(lerp(colors.primary, colors.tertiary, BETWEEN), colors.onSurface, LIFT)
        QualityLevel.HIGH -> colors.tertiary
        QualityLevel.STANDARD -> lerp(colors.tertiary, colors.surface, FADED)
        QualityLevel.LOW -> lerp(colors.onSurfaceVariant, colors.surface, DIM)
        QualityLevel.UNKNOWN -> colors.outline
    }
}

private const val BETWEEN = 0.55f
private const val LIFT = 0.22f
private const val FADED = 0.38f
private const val DIM = 0.18f
private const val LEGEND_COLUMNS = 2
private val LEGEND_DOT = 9.dp
private val BAR_HEIGHT = 11.dp
private val BAR_GAP = 2.dp
private val MIN_PART = 4.dp
private val PART_CORNER = 4.dp
