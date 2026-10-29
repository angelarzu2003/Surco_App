package dev.angel.sonora.core.ui.glass

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.theme.Dimens
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private data class ChipBounds(val x: Int, val width: Int, val height: Int)

/**
 * Fila de chips donde solo uno está activo (pestañas de Biblioteca, filtros de Búsqueda…). La cápsula de vidrio
 * no aparece de golpe en el chip nuevo: se desliza y se estira con un resorte desde el anterior, como la burbuja
 * de la barra inferior. Si el chip elegido queda fuera de la vista, la fila se desplaza hasta mostrarlo.
 */
@Composable
fun <T> GlassChipGroup(
    options: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = Dimens.ScreenPadding),
) {
    val scroll = rememberScrollState()
    val bounds = remember { mutableStateMapOf<Int, ChipBounds>() }
    val selectedIndex = options.indexOf(selected)
    val target = bounds[selectedIndex]
    val x = remember { Animatable(0f) }
    val width = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    val indicatorAlpha by animateFloatAsState(if (selectedIndex >= 0 && shown) 1f else 0f, label = "chip-indicator-alpha")
    val startPadding = with(LocalDensity.current) { contentPadding.calculateStartPadding(LocalLayoutDirection.current).roundToPx() }

    LaunchedEffect(selectedIndex, target) {
        if (target == null) {
            shown = false
            return@LaunchedEffect
        }
        coroutineScope {
            if (shown) {
                launch { x.animateTo(target.x.toFloat(), CHIP_SPRING) }
                launch { width.animateTo(target.width.toFloat(), CHIP_SPRING) }
            } else {
                // La primera vez (o después de no tener ninguno) no hay de dónde venir: aparece en su lugar.
                x.snapTo(target.x.toFloat())
                width.snapTo(target.width.toFloat())
                shown = true
            }
            launch {
                val left = target.x
                val right = target.x + target.width + startPadding * 2
                when {
                    left < scroll.value -> scroll.animateScrollTo(left)
                    right > scroll.value + scroll.viewportSize -> scroll.animateScrollTo(right - scroll.viewportSize)
                }
            }
        }
    }

    Box(modifier.fillMaxWidth().horizontalScroll(scroll).padding(contentPadding)) {
        target?.let { chip ->
            Box(
                Modifier
                    .offset { IntOffset(x.value.roundToInt(), 0) }
                    .layout { measurable, _ ->
                        val w = width.value.roundToInt().coerceAtLeast(0)
                        val placeable = measurable.measure(Constraints.fixed(w, chip.height))
                        layout(w, chip.height) { placeable.place(0, 0) }
                    }
                    .alpha(indicatorAlpha)
                    .liquidGlass(CircleShape, GlassWeight.Control, fill = GlassDefaults.selectedFill()),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { index, option ->
                val isSelected = index == selectedIndex
                val colors = MaterialTheme.colorScheme
                val interaction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .onPlaced { coordinates ->
                            val position = coordinates.positionInParent()
                            bounds[index] = ChipBounds(position.x.roundToInt(), coordinates.size.width, coordinates.size.height)
                        }
                        .clip(CircleShape)
                        .interactionStates(interaction, CircleShape)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Tab,
                        ) { onSelect(option) }
                        .semantics { this.selected = isSelected }
                        .heightIn(min = Dimens.MinTouchTarget - 8.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label(option),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) colors.onBackground else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Contenido de una pestaña que reemplaza a otra: entra desde el lado de la pestaña elegida ([direction] 1 = derecha,
 * -1 = izquierda) mientras la anterior sale hacia el contrario, como la cápsula que se desliza en [GlassChipGroup].
 * Solo desliza: el contenido se desvanece con `fadeWithoutLayer(this, TAB_CONTENT_MS)`, sin capa aparte.
 */
fun tabContentTransform(direction: Int): ContentTransform =
    slideInHorizontally(tween(TAB_CONTENT_MS)) { it / TAB_CONTENT_SLIDE * direction } togetherWith
        slideOutHorizontally(tween(TAB_CONTENT_MS)) { -it / TAB_CONTENT_SLIDE * direction }

const val TAB_CONTENT_MS = 260
private const val TAB_CONTENT_SLIDE = 6

private val CHIP_SPRING = spring<Float>(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
