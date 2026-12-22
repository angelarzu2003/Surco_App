package dev.angel.sonora.core.ui.navigation

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dev.angel.sonora.core.ui.flight.LocalScreenArrival
import dev.angel.sonora.core.ui.flight.ScreenArrival
import dev.angel.sonora.core.ui.performance.LocalEcoMode

/**
 * Destino de navegación que se desvanece al entrar y salir sin dibujarse en una capa aparte.
 *
 * El `fadeIn`/`fadeOut` de Navigation pone la pantalla entera en una capa fuera de pantalla para aplicarle la
 * transparencia: durante la transición son dos capas del tamaño de la pantalla por cuadro, además del vidrio
 * líquido que vuelve a refractar todo. Con [CompositingStrategy.ModulateAlpha] la transparencia se aplica a cada
 * trazo al dibujarlo y esas capas no existen (menos memoria de video por cuadro en el teléfono; en el emulador, con la
 * GPU de la PC, la diferencia no se notó). Las transiciones del NavHost quedan solo con el deslizamiento.
 */
fun NavGraphBuilder.screen(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
) {
    composable(route, arguments) { entry ->
        val shown = transition.animateFloat(transitionSpec = { tween(SCREEN_FADE_MS, easing = FastOutSlowInEasing) }, label = "shown") {
            if (it == EnterExitState.Visible) 1f else 0f
        }
        val arrival = remember(transition) {
            ScreenArrival(
                entering = { transition.currentState != EnterExitState.Visible && transition.targetState == EnterExitState.Visible },
                shown = { shown.value },
            )
        }
        CompositionLocalProvider(LocalScreenArrival provides arrival) {
            Box(Modifier.fadeWithoutLayer(this)) { content(entry) }
        }
    }
}

/**
 * Desvanecido de lo que entra o sale en un [AnimatedVisibilityScope] (destino, pestaña de Biblioteca…) aplicado a cada
 * trazo, sin capa fuera de pantalla. Úsalo con transiciones que solo deslizan.
 */
@Composable
fun Modifier.fadeWithoutLayer(scope: AnimatedVisibilityScope, durationMs: Int = SCREEN_FADE_MS): Modifier {
    if (LocalEcoMode.current) return this
    val alpha by scope.transition.animateFloat(
        transitionSpec = { tween(durationMs, easing = FastOutSlowInEasing) },
        label = "fade-without-layer",
    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
    return graphicsLayer {
        this.alpha = alpha
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

/** Igual que la duración del deslizamiento del NavHost. */
const val SCREEN_FADE_MS = 320
