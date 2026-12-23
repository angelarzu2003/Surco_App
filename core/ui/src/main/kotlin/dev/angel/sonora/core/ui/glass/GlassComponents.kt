package dev.angel.sonora.core.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.theme.LocalPastelColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Barra superior minimalista: sin fondo; el contenido y el fondo ambiental se ven detrás. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SonoraTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = title,
        modifier = modifier,
        navigationIcon = { Box(Modifier.padding(start = 8.dp)) { navigationIcon() } },
        actions = { Row(Modifier.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions) },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
        ),
    )
}

/**
 * Progreso (0–1) de "presionado": se hunde enseguida y al soltar vuelve con un rebote suave. Un toque muy corto también
 * llega al fondo antes de volver; si no, casi no se vería.
 */
@Composable
fun rememberPressProgress(interactionSource: InteractionSource): () -> Float {
    val progress = remember(interactionSource) { Animatable(0f) }
    LaunchedEffect(interactionSource) {
        var release: Job? = null
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    release?.cancel()
                    progress.animateTo(1f, tween(PRESS_MS))
                }

                is PressInteraction.Release, is PressInteraction.Cancel -> release = launch { progress.animateTo(0f, RELEASE) }
            }
        }
    }
    return remember(progress) { { progress.value } }
}

private const val PRESS_MS = 70
private val RELEASE = spring<Float>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)

/** Botón de vidrio líquido en cápsula. [tint] lo colorea (por ejemplo, con el acento en la acción principal). */
@Composable
fun LiquidButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    contentColor: Color = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onBackground else Color.White,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Row(
            modifier = modifier
                .interactionStates(interaction, CircleShape, enabled)
                .liquidGlass(CircleShape, GlassWeight.Control, tint = tint, pressProgress = press)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .height(Dimens.MinTouchTarget)
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** Botón redondo de vidrio con un ícono (atrás, buscar, ajustes…). */
@Composable
fun LiquidIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = ICON_BUTTON_SIZE,
    enabled: Boolean = true,
    /** Color del ícono cuando el botón está "encendido" (p. ej. el visualizador); por defecto, el del texto. */
    tint: Color? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    // El vidrio mide 44 dp, pero el área que se puede tocar llega a los 48 dp que pide la accesibilidad.
    Box(modifier.minimumInteractiveComponentSize(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(size)
                .interactionStates(interaction, CircleShape, enabled)
                .liquidGlass(CircleShape, GlassWeight.Control, pressProgress = press)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = icon, contentDescription = contentDescription, tint = tint ?: MaterialTheme.colorScheme.onBackground)
        }
    }
}

/**
 * Chip minimalista: sin seleccionar es solo texto; el seleccionado es una cápsula de vidrio líquido
 * (como la pestaña activa en Liquid Glass).
 */
@Composable
fun GlassChip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    val states = modifier.interactionStates(interaction, CircleShape)
    val base = if (selected) {
        states.liquidGlass(CircleShape, GlassWeight.Control, fill = GlassDefaults.selectedFill(), pressProgress = press)
    } else {
        states
    }
    Box(
        modifier = base
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .heightIn(min = Dimens.MinTouchTarget - 8.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.onBackground else colors.onSurfaceVariant,
        )
    }
}

/**
 * Grupo de opciones (por ejemplo, en Ajustes). Es contenido, no un control: según las guías de Liquid Glass
 * no lleva vidrio, solo un velo translúcido y un borde de un pelo.
 */
@Composable
fun GlassCard(modifier: Modifier = Modifier, inset: Dp = Dimens.ScreenPadding, content: @Composable ColumnScope.() -> Unit) {
    val onBackground = MaterialTheme.colorScheme.onBackground
    val shape = RoundedCornerShape(Dimens.GlassCorner)
    // Rosa: velo blanco lechoso con borde rosado (sobre pastel, el velo oscuro se ve gris).
    val pastel = LocalPastelColors.current
    val fill = pastel?.glass?.copy(alpha = CARD_FILL_PASTEL) ?: onBackground.copy(alpha = CARD_FILL_ALPHA)
    val border = if (pastel != null) MaterialTheme.colorScheme.outline else onBackground.copy(alpha = CARD_BORDER_ALPHA)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = inset)
            .background(fill, shape)
            .border(HAIRLINE, border, shape)
            .padding(vertical = 4.dp),
        content = content,
    )
}

private val ICON_BUTTON_SIZE = 44.dp
private val HAIRLINE = 0.5.dp
private const val CARD_FILL_ALPHA = 0.05f
private const val CARD_BORDER_ALPHA = 0.08f
private const val CARD_FILL_PASTEL = 0.6f
