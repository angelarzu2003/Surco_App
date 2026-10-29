package dev.angel.sonora.core.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.getValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Estados de interacción de los controles de vidrio (que no usan el "ripple" de Material):
 * - **Foco** (teclado, control por botones de accesibilidad): contorno de 2 dp en el color de acento.
 * - **Puntero encima** (mouse, teléfono conectado a una pantalla): un velo leve.
 * - **Deshabilitado**: todo el control a 38 % y sin respuesta (eso último lo pone el `clickable(enabled = …)`).
 * - **Presionado**: lo dibuja el propio vidrio ([rememberPressProgress]).
 * Va antes del vidrio (así la transparencia de "deshabilitado" lo incluye y el contorno queda encima) y antes del
 * `clickable` que comparte [interaction].
 */
fun Modifier.interactionStates(interaction: InteractionSource, shape: Shape, enabled: Boolean = true): Modifier = composed {
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    this
        .then(if (enabled) Modifier else Modifier.alpha(DISABLED_ALPHA))
        .then(if (hovered && enabled) Modifier.background(colors.onBackground.copy(alpha = HOVER_ALPHA), shape) else Modifier)
        .then(if (focused) Modifier.border(FOCUS_RING, colors.primary, shape) else Modifier)
}

/** Transparencia de un control deshabilitado (la misma que usa Material). */
const val DISABLED_ALPHA = 0.38f
private const val HOVER_ALPHA = 0.08f
private val FOCUS_RING = 2.dp
