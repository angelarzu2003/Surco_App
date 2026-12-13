package dev.angel.sonora.core.ui.glass

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.theme.LocalPastelTheme

/**
 * Slider minimalista (estilo Apple Music / OriginOS): pista fina sin marcas y un punto pequeño
 * que crece mientras se arrastra. Misma API que el Slider de Material.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinimalSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    // Rosa: el deslizador va en el acento; en los demás temas, en el color del texto (minimalista).
    val content = if (LocalPastelTheme.current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
    val colors = SliderDefaults.colors(
        thumbColor = content,
        activeTrackColor = content,
        inactiveTrackColor = content.copy(alpha = INACTIVE_TRACK_ALPHA),
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
        disabledThumbColor = Color.Transparent,
    )
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val thumbSize by animateDpAsState(if (dragged || pressed) 18.dp else 10.dp, label = "sliderThumb")
    // Material3 1.5: el slider con punto y pista propios va con un SliderState. El valor lo sigue mandando quien lo usa.
    val state = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    SideEffect { if (state.value != value) state.value = value }
    Slider(
        state = state,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
        interactionSource = interaction,
        // Punto y pista van en cajas de la misma altura, centrados: Material los acomoda por separado y, con alturas
        // distintas (10 dp contra 4 dp), el punto quedaba montado arriba de la línea.
        thumb = { _ ->
            Box(Modifier.size(SLOT_HEIGHT), contentAlignment = Alignment.Center) {
                Box(Modifier.size(thumbSize).background(if (enabled) content else Color.Transparent, CircleShape))
            }
        },
        track = { state ->
            Box(Modifier.fillMaxWidth().height(SLOT_HEIGHT), contentAlignment = Alignment.Center) {
                SliderDefaults.Track(
                    sliderState = state,
                    colors = colors,
                    enabled = enabled,
                    thumbTrackGapSize = 0.dp,
                    drawStopIndicator = null,
                    drawTick = { _, _ -> },
                    modifier = Modifier.fillMaxWidth().height(TRACK_HEIGHT),
                )
            }
        },
    )
}

private const val INACTIVE_TRACK_ALPHA = 0.2f

/** Alto común del punto (el más grande, al arrastrar) y de la pista. */
private val SLOT_HEIGHT = 20.dp
private val TRACK_HEIGHT = 4.dp
