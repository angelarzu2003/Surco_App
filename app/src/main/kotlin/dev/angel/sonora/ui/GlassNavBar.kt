package dev.angel.sonora.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import dev.angel.sonora.core.ui.actions.LocalVideosEnabled
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.GlassWeight
import dev.angel.sonora.core.ui.glass.interactionStates
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.theme.Dimens
import kotlinx.coroutines.flow.map

/**
 * Pestaña tocada: siempre abre su pantalla principal, nunca la subpantalla donde te quedaste (Ajustes, Calidad,
 * un álbum…). Se vacía la pila hasta Inicio sin guardar estados, así que tampoco "regresa" a lo de antes.
 */
internal fun NavHostController.openTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id)
        launchSingleTop = true
    }
}

/**
 * Navegación inferior: cápsula de vidrio líquido flotante. La pestaña activa se marca con una burbuja
 * que se desliza con un resorte de una pestaña a otra, como en Liquid Glass.
 */
@Composable
internal fun GlassNavBar(navController: NavHostController) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val videos = LocalVideosEnabled.current
    val tabs = remember(videos) { TopLevel.shown(videos) }
    val current = tabs.firstOrNull { item -> destination?.hierarchy?.any { it.route == item.route } == true }
    // Pestaña dueña de lo que se ve: Ajustes, Búsqueda o un álbum se abren encima y la burbuja se queda en ella.
    var owner by rememberSaveable { mutableStateOf(TopLevel.HOME) }
    LaunchedEffect(current) { current?.let { owner = it } }
    val selectedIndex = tabs.indexOf(current ?: owner).coerceAtLeast(0)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(Dimens.FloatingBarHeight)
            .liquidGlass(CircleShape, GlassWeight.Bar)
            .padding(NAV_INNER_PADDING),
    ) {
        val tabWidth = maxWidth / tabs.size
        val bubbleOffset by animateDpAsState(
            targetValue = tabWidth * selectedIndex,
            animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
            label = "tab-bubble",
        )
        Box(
            Modifier
                .offset { IntOffset(bubbleOffset.roundToPx(), 0) }
                .width(tabWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(GlassDefaults.selectedFill()),
        )
        // La barra mide lo mismo con cualquier tamaño de letra: sus etiquetas crecen solo mientras quepan.
        val density = LocalDensity.current
        val maxScale = navFontScale(tabs, tabWidth)
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(maxScale))) {
            Row(Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, item ->
                    val selected = index == selectedIndex
                    val color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .interactionStates(interaction, CircleShape)
                            .selectable(
                                selected = selected,
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Tab,
                            ) {
                                // Ya en la pantalla principal de esa pestaña: no pasa nada. Desde una subpágina suya (un
                                // álbum abierto en Biblioteca, Ajustes) o desde otra pestaña, se va a su pantalla principal.
                                if (item != current) navController.openTab(item.route)
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(if (selected) item.selected else item.unselected, contentDescription = null, tint = color)
                        Text(text = stringResource(item.label), style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Cuánto pueden crecer las etiquetas sin que se corte la más larga ("Biblioteca") en una pestaña de [tabWidth]. */
@Composable
private fun navFontScale(tabs: List<TopLevel>, tabWidth: Dp): Float {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall
    val labels = tabs.map { stringResource(it.label) }
    val density = LocalDensity.current.density
    return remember(measurer, style, labels, density, tabWidth) {
        val widest = labels.maxOf { measurer.measure(it, style, maxLines = 1, density = Density(density, 1f)).size.width }
        ((tabWidth - NAV_LABEL_MARGIN * 2).value * density / widest).coerceIn(1f, NAV_MAX_FONT_SCALE)
    }
}

/** A los lados de la etiqueta: las esquinas redondas de la pestaña la recortarían. */
private val NAV_LABEL_MARGIN = 6.dp
private val NAV_INNER_PADDING = 4.dp

private const val NAV_MAX_FONT_SCALE = 1.3f
