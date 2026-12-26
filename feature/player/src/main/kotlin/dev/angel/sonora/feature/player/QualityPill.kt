package dev.angel.sonora.feature.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.ui.format.qualityLevelLabel
import dev.angel.sonora.core.ui.glass.GlassWeight
import dev.angel.sonora.core.ui.glass.interactionStates
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.glass.rememberPressProgress
import dev.angel.sonora.feature.player.R as PlayerR

/** La calidad de lo que suena, entre los tiempos de la línea de avance. Tocarla abre "Calidad de audio". */
@Composable
internal fun QualityPill(level: QualityLevel, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = qualityLevelLabel(level) ?: return
    val ink = qualityBrush(level, plain = MaterialTheme.colorScheme.onSurfaceVariant)
    val description = stringResource(PlayerR.string.quality_sheet_title_of, label)
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    Row(
        modifier = modifier
            .interactionStates(interaction, CircleShape)
            .liquidGlass(CircleShape, GlassWeight.Control, pressProgress = press)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .heightIn(min = PILL_HEIGHT)
            .padding(start = 9.dp, end = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QualityBars(PILL_WAVE, ink, Modifier.size(width = 13.dp, height = 12.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium.copy(brush = ink, fontWeight = FontWeight.Bold),
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** El color de la calidad: sin pérdida lleva el degradado del tema; las demás, [plain]. */
@Composable
@ReadOnlyComposable
internal fun qualityBrush(level: QualityLevel, plain: Color): Brush {
    if (!level.isLossless) return SolidColor(plain)
    val colors = MaterialTheme.colorScheme
    // Un poco hacia el color del texto para que se lea también en letras pequeñas.
    val start = lerp(colors.primary, colors.onBackground, PRIMARY_TO_TEXT)
    val end = lerp(colors.tertiary, colors.onBackground, TERTIARY_TO_TEXT)
    return Brush.horizontalGradient(listOf(start, end))
}

internal val QualityLevel.isLossless: Boolean get() = this == QualityLevel.HI_RES || this == QualityLevel.LOSSLESS

/** El alto de la etiqueta, que también es el de la fila de los tiempos: así nada se mueve cuando todavía no se sabe. */
internal val PILL_HEIGHT = 24.dp

private val PILL_WAVE = listOf(0.3f, 0.7f, 1f, 0.55f, 0.3f)
private const val PRIMARY_TO_TEXT = 0.25f
private const val TERTIARY_TO_TEXT = 0.42f
