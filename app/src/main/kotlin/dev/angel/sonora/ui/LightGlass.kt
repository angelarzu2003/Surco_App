package dev.angel.sonora.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.GlassWeight
import dev.angel.sonora.core.ui.glass.interactionStates
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.glass.rememberPressProgress

// Vidrio claro para las pantallas con su propio fondo de color (el recorrido y el mosaico de cambios): no siguen el tema.

/** Vidrio blanco con letra oscura: el botón principal. */
@Composable
internal fun WhitePill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    GlassPill(onClick, modifier, Color.White.copy(alpha = WHITE_ALPHA), PILL, enabled) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = WHITE_INK,
            textAlign = TextAlign.Center,
        )
    }
}

/** Vidrio transparente con letra clara, del mismo alto que [WhitePill]: el botón de al lado. */
@Composable
internal fun ClearPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    GlassPill(onClick, modifier, inner = PILL, enabled = enabled) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = INK, textAlign = TextAlign.Center)
    }
}

/** Botón de vidrio líquido con su propio velo ([fill]); [inner] mide lo de adentro. */
@Composable
internal fun GlassPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Color = clearFill(),
    inner: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .interactionStates(interaction, CircleShape)
            .liquidGlass(CircleShape, GlassWeight.Control, Color.Transparent, fill, press)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .then(inner),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Con el tema claro el vidrio es blanco: lleva un velo oscuro para que se lea su letra clara. */
@Composable
@ReadOnlyComposable
private fun clearFill(): Color = if (GlassDefaults.isDark()) INK.copy(alpha = CLEAR_ALPHA) else WHITE_INK.copy(alpha = SHADE_ALPHA)

/** Hora y batería en blanco mientras está a la vista: con el tema claro eran oscuras sobre el color y sobre el velo. */
@Composable
internal fun LightBarIcons() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val status = bars.isAppearanceLightStatusBars
        val navigation = bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        onDispose {
            bars.isAppearanceLightStatusBars = status
            bars.isAppearanceLightNavigationBars = navigation
        }
    }
}

internal val INK = Color(0xFFF7F7FA)
private val WHITE_INK = Color(0xFF1B1B26)
private val PILL = Modifier.heightIn(min = 52.dp).padding(horizontal = 24.dp, vertical = 8.dp)
private const val WHITE_ALPHA = 0.88f
private const val CLEAR_ALPHA = 0.16f
private const val SHADE_ALPHA = 0.55f
private const val DISABLED_ALPHA = 0.55f
