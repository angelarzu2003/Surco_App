package dev.angel.sonora.feature.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.angel.sonora.core.ui.flight.LocalArtworkFlight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Estado del reproductor expandible: [progress] va de 0 (mini reproductor) a 1 (pantalla completa).
 *
 * El gesto manda: arrastrar hacia arriba el mini reproductor (o hacia abajo el reproductor) mueve [progress] con el
 * dedo cuadro a cuadro, y al soltar se completa con un resorte que hereda la velocidad del gesto. Cualquier
 * animación se puede interrumpir agarrándola otra vez. Así no hay "salto" entre el gesto y la transición.
 */
@Stable
class PlayerSheetState internal constructor(initial: Float, private val scope: CoroutineScope) {
    val progress = Animatable(initial)

    /** Destino actual (abierto o cerrado); cambia al soltar el gesto o al tocar. */
    var expanded by mutableStateOf(initial > 0f)
        private set

    /** Recorrido del gesto completo (px): la distancia entre el mini reproductor y la parte de arriba. */
    internal var travelPx by mutableFloatStateOf(1f)

    /** Mientras sea mayor que 0 el reproductor está compuesto (aunque se esté abriendo o cerrando). */
    val isVisible: Boolean by derivedStateOf { progress.value > 0f || progress.targetValue > 0f }

    /** El arrastre mueve el reproductor con el dedo; [deltaPx] negativo = hacia arriba. */
    fun dragBy(deltaPx: Float) {
        val next = (progress.value - deltaPx / travelPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        scope.launch { progress.snapTo(next) }
    }

    /** Al soltar: decide con la velocidad (un movimiento rápido basta) o con la posición, y devuelve el destino. */
    fun settle(velocityPx: Float): Boolean {
        val expand = when {
            velocityPx < -FLING_VELOCITY -> true
            velocityPx > FLING_VELOCITY -> false
            else -> progress.value > HALFWAY
        }
        animateTo(expand, -velocityPx / travelPx.coerceAtLeast(1f))
        return expand
    }

    fun animateTo(expanded: Boolean, initialVelocity: Float = 0f) {
        this.expanded = expanded
        val target = if (expanded) 1f else 0f
        if (progress.value == target && progress.targetValue == target) return
        scope.launch { progress.animateTo(target, SPRING, initialVelocity) }
    }

    private companion object {
        const val HALFWAY = 0.5f

        /** px/s: más rápido que esto decide la dirección aunque el dedo haya recorrido poco. */
        const val FLING_VELOCITY = 1_200f

        /** Resorte crítico casi sin rebote: rápido al inicio, suave al final (se siente "físico" a 120 Hz). */
        val SPRING: AnimationSpec<Float> = spring(dampingRatio = 0.92f, stiffness = Spring.StiffnessMediumLow)
    }
}

@Composable
fun rememberPlayerSheetState(expanded: Boolean): PlayerSheetState {
    val scope = rememberCoroutineScope()
    return remember { PlayerSheetState(if (expanded) 1f else 0f, scope) }
}

/**
 * Contenedor del reproductor con transformación de contenedor (container transform): la píldora del mini
 * reproductor crece hasta ocupar toda la pantalla. Los bordes laterales se abren de forma continua desde los
 * márgenes de la píldora hasta el borde (nunca se ve un rectángulo cortado), las esquinas pasan de píldora a
 * las de la pantalla y el contenido aparece con un fundido corto cuando ya hay espacio para él.
 *
 * Todo se lee en la fase de dibujo (graphicsLayer): mover el dedo no recompone nada, solo redibuja la capa, lo
 * que mantiene la animación a la frecuencia máxima de la pantalla (90/120 Hz).
 *
 * @param collapsedHeight alto desde el borde inferior hasta la parte de arriba del mini reproductor.
 * @param collapsedInset margen lateral de la píldora.
 */
@Composable
fun ExpandablePlayer(
    state: PlayerSheetState,
    collapsedHeight: Dp,
    collapsedInset: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val flight = LocalArtworkFlight.current
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    val startOffsetPx = with(density) { collapsedHeight.toPx() }
    val insetPx = with(density) { collapsedInset.toPx() }
    val pillRadiusPx = with(density) { PILL_RADIUS.toPx() }
    val screenRadiusPx = with(density) { SCREEN_RADIUS.toPx() }
    // Se mide siempre (aunque esté cerrado): el primer arrastre del mini reproductor ya necesita el recorrido.
    // Una caja vacía sin gestos no intercepta toques.
    Box(Modifier.fillMaxSize().onSizeChanged { state.travelPx = (it.height - startOffsetPx).coerceAtLeast(1f) })
    if (!state.isVisible) return
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = state.progress.value
                // La parte de arriba del reproductor parte de la parte de arriba de la píldora.
                translationY = (1f - p) * (size.height - startOffsetPx)
                // Lados: del margen de la píldora al borde de la pantalla. Esquinas: de píldora a las de la pantalla
                // y, ya abierto, rectas (sin recorte que se note contra el borde físico).
                val radius = if (p >= 1f - DONE) 0f else lerp(pillRadiusPx, screenRadiusPx, p)
                shape = InsetRoundedShape(lerp(insetPx, 0f, p), radius)
                clip = true
                shadowElevation = lerp(0f, SHADOW_PX, (p / SHADOW_FULL_AT).coerceAtMost(1f))
            }
            .background(container),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = state.progress.value
                    alpha = ((p - CONTENT_FADE_START) / CONTENT_FADE_LENGTH).coerceIn(0f, 1f)
                    // Un leve acercamiento acompaña al fundido (como en Apple Music / YouTube Music).
                    val scale = lerp(CONTENT_START_SCALE, 1f, p)
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = CONTENT_ORIGIN
                }
                .onPlaced { flight?.playerRoot = it },
        ) { content() }
    }
}

/** La pantalla de atrás se aleja un poco mientras se abre el reproductor (efecto de profundidad, como una tarjeta). */
fun Modifier.behindPlayer(state: PlayerSheetState): Modifier = graphicsLayer {
    val p = state.progress.value
    val scale = lerp(1f, BEHIND_SCALE, p)
    scaleX = scale
    scaleY = scale
}

/** Mini reproductor: se desvanece en el primer tramo del gesto, mientras la píldora se convierte en el reproductor. */
fun Modifier.miniPlayerFade(state: PlayerSheetState): Modifier = graphicsLayer {
    val p = state.progress.value
    alpha = 1f - (p / MINI_FADE_LENGTH).coerceIn(0f, 1f)
}

/** Color del velo detrás del reproductor (se dibuja con alfa según el avance). */
@Composable
fun PlayerScrim(state: PlayerSheetState) {
    if (!state.isVisible) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = state.progress.value * SCRIM_ALPHA }
            .background(Color.Black),
    )
}

/** Rectángulo con márgenes laterales y esquinas redondas; al ser un data class, cada valor nuevo redibuja el recorte. */
private data class InsetRoundedShape(val insetPx: Float, val radiusPx: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(insetPx, 0f, size.width - insetPx, size.height, CornerRadius(radiusPx)))
}

private val PILL_RADIUS = 36.dp
private val SCREEN_RADIUS = 28.dp
private const val SHADOW_PX = 24f

/** La sombra llega completa en el primer cuarto del gesto. */
private const val SHADOW_FULL_AT = 0.25f

/** El contenido crece desde arriba al centro, como si saliera de la píldora. */
private val CONTENT_ORIGIN = TransformOrigin(0.5f, 0f)
private const val CONTENT_FADE_START = 0.08f
private const val CONTENT_FADE_LENGTH = 0.42f
private const val CONTENT_START_SCALE = 0.94f
private const val BEHIND_SCALE = 0.94f
private const val MINI_FADE_LENGTH = 0.25f
private const val SCRIM_ALPHA = 0.45f
private const val DONE = 0.001f

/** La sombra llega completa al primer cuarto de la apertura. */
private const val SHADOW_RAMP = 4f
private const val CENTER = 0.5f
