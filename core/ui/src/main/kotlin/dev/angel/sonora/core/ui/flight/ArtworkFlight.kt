package dev.angel.sonora.core.ui.flight

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp

/** Dónde está dibujada una portada (px de la ventana) y cuánto se redondean sus esquinas. */
data class FlightSpot(val bounds: Rect, val cornerPx: Float) {
    /** El punto intermedio entre este lugar y [other]: [t] va de 0 (aquí) a 1 (allá). */
    fun towards(other: FlightSpot, t: Float) = FlightSpot(lerp(bounds, other.bounds, t), lerp(cornerPx, other.cornerPx, t))

    /** El mismo centro, a otra escala (la portada grande se encoge en pausa). */
    fun scaled(scale: Float): FlightSpot {
        val width = bounds.width * scale
        val height = bounds.height * scale
        val topLeft = Offset(bounds.center.x - width / 2, bounds.center.y - height / 2)
        return FlightSpot(Rect(topLeft, Size(width, height)), cornerPx * scale)
    }
}

/**
 * La portada de lo que suena es una sola y viaja: de la tarjeta de Inicio al mini reproductor y de ahí al reproductor
 * grande, siguiendo al dedo. Cada lugar dice dónde la tiene ([hero], [mini], [player]) y, mientras viaja, ninguno la
 * dibuja: la dibuja [FlyingArtwork] encima de todo.
 *
 * Todo se lee al dibujar (en `graphicsLayer`), así que moverla no recompone nada.
 */
@Stable
class ArtworkFlight(
    /** Cuánto está abierto el reproductor: 0 cerrado, 1 a pantalla completa. */
    private val sheet: () -> Float,
) {
    /** En Modo Eco no viaja: cada pantalla dibuja la suya. */
    var enabled by mutableStateOf(true)

    var hero by mutableStateOf<FlightSpot?>(null)
    var mini by mutableStateOf<FlightSpot?>(null)
    var player by mutableStateOf<FlightSpot?>(null)

    /** Escala de la portada grande (en pausa se encoge). */
    var playerScale: () -> Float = { 1f }

    /** El contenido del reproductor grande, ya abierto: sus lugares se miden desde aquí y no desde donde va la hoja. */
    var playerRoot: LayoutCoordinates? = null

    /** La tarjeta de Inicio está a la vista: la portada va ahí y el mini reproductor se esconde. */
    var heroOnScreen by mutableStateOf(false)

    /** 0: en la tarjeta de Inicio. 1: en el mini reproductor. */
    val dock = Animatable(1f)

    private val docking: Boolean get() = dock.value != 0f && dock.value != 1f && hero != null && mini != null
    private val opening: Boolean get() = sheet() > 0f && sheet() < 1f && player != null && collapsed() != null

    /** Va de un lugar a otro ahora mismo. */
    val flying: Boolean get() = enabled && (docking || opening)

    val heroAlpha: Float get() = if (!enabled || (dock.value == 0f && !opening)) 1f else 0f
    val miniAlpha: Float get() = if (!enabled || (dock.value == 1f && !opening)) 1f else 0f
    val playerAlpha: Float get() = if (enabled && opening) 0f else 1f

    /** La tarjeta la tiene por completo: el mini reproductor no se ve ni se puede tocar. */
    val miniHidden: Boolean get() = heroOnScreen && dock.value == 0f

    private fun collapsed(): FlightSpot? {
        val card = hero
        val pill = mini
        return when {
            card == null || dock.value == 1f -> pill
            pill == null || dock.value == 0f -> card
            else -> card.towards(pill, dock.value)
        }
    }

    /** Dónde va la portada en este cuadro. */
    fun spot(): FlightSpot? {
        val from = collapsed() ?: return null
        val to = player ?: return from
        return from.towards(to.scaled(playerScale()), sheet().coerceIn(0f, 1f))
    }

    /** Lleva la portada a la tarjeta o al mini reproductor; [animate] falso la pone ahí sin viaje. */
    suspend fun dockTo(toHero: Boolean, animate: Boolean) {
        val target = if (toHero) 0f else 1f
        if (animate && enabled) dock.animateTo(target, SPRING) else dock.snapTo(target)
    }

    private companion object {
        /** Un poco de rebote al llegar, sin que se sienta lento. */
        val SPRING = spring<Float>(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
    }
}

/** null fuera de la app (vistas previas y pruebas): cada portada se dibuja en su lugar. */
val LocalArtworkFlight = staticCompositionLocalOf<ArtworkFlight?> { null }

/** Avisa dónde quedó esta portada dentro de la ventana. */
fun Modifier.flightSpot(cornerPx: Float, onSpot: (FlightSpot) -> Unit): Modifier = onGloballyPositioned { coordinates ->
    onSpot(FlightSpot(Rect(coordinates.positionInRoot(), coordinates.size.toSize()), cornerPx))
}
