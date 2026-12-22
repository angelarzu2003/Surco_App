package dev.angel.sonora.core.ui.flight

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.toSize

/**
 * La portada de una lista, un álbum o un artista viaja de donde se tocó a su pantalla, y de vuelta al regresar.
 *
 * Es una pieza propia y no la de Compose (`SharedTransitionLayout`) porque aquella mide dos veces todo lo que tiene
 * dentro, también al desplazar las listas. Aquí cada portada solo se anota ([travellingCover]) y, si al abrir una pantalla
 * la otra tenía la misma, [TravellingCover] dibuja una sola yendo de un lugar al otro.
 */
@Stable
class CoverTravel {
    private val covers = mutableListOf<CoverNode>()

    /** Desde dónde se miden los lugares: la capa que dibuja el viaje. */
    internal var root: LayoutCoordinates? = null

    internal var trip by mutableStateOf<CoverTrip?>(null)
        private set

    internal fun enter(cover: CoverNode) {
        covers += cover
    }

    internal fun leave(cover: CoverNode) {
        covers -= cover
        // La que iba a recibirla ya no está (se arrepintió a medio gesto de volver): cada una dibuja la suya.
        if (trip?.to === cover) trip = null
    }

    /** [cover] acaba de colocarse en una pantalla que está entrando: si la que sale tiene la misma, viaja. */
    internal fun arrive(cover: CoverNode) {
        if (root == null || cover.arrival.shown() > LATEST_START) return
        val from = covers.lastOrNull {
            it.key == cover.key && it.header != cover.header && it.arrival !== cover.arrival && onScreen(it)
        }
        if (from != null) trip = CoverTrip(from, cover)
    }

    internal fun finish(ended: CoverTrip) {
        if (trip === ended) trip = null
    }

    internal fun hides(cover: CoverNode): Boolean {
        val current = trip ?: return false
        return when {
            // La de llegada, desde el principio: si no, asomaba en su lugar justo antes del viaje.
            cover === current.to -> !current.ready || current.progress() < current.landing

            cover === current.from -> current.ready && current.progress() >= current.takeoff

            else -> false
        }
    }

    /** Dónde está [cover] ahora mismo, con la pantalla deslizándose y todo; null si ya no se dibuja. */
    internal fun spot(cover: CoverNode): FlightSpot? {
        val layer = root?.takeIf { it.isAttached }
        val place = cover.place?.takeIf { it.isAttached }
        if (layer == null || place == null) return null
        return FlightSpot(layer.localBoundingBoxOf(place, clipBounds = false), cover.cornerPx())
    }

    private fun onScreen(cover: CoverNode): Boolean {
        val bounds = spot(cover)?.bounds
        val size = root?.size?.toSize()
        return bounds != null && size != null && bounds.overlaps(Rect(0f, 0f, size.width, size.height))
    }

    internal companion object {
        /** Con la pantalla ya casi en su lugar (tardó en cargar) no empieza un viaje: se vería como un salto. */
        const val LATEST_START = 0.6f
    }
}

/** Un viaje en curso, de la pantalla que sale a la que entra. */
@Stable
internal class CoverTrip(val from: CoverNode, val to: CoverNode) {
    /** La imagen que viaja ya está dibujada; hasta entonces cada pantalla enseña la suya. */
    var ready by mutableStateOf(false)
        private set
    private var start = 0f

    /** Hasta aquí aparece poco a poco sobre la de salida; 0: sale tal cual. */
    val takeoff: Float = if (from.role == CoverRole.VEILED_HEADER) VEIL else 0f

    /** Desde aquí se desvanece sobre la de la pantalla que entra, que está nítida. */
    val landing: Float = if (to.role == CoverRole.VEILED_HEADER) 1f - VEIL else SETTLED

    fun depart() {
        start = to.arrival.shown()
        ready = true
    }

    /** 0 en el lugar de salida, 1 en el de llegada: va con la transición de la pantalla (y con el gesto de volver). */
    fun progress(): Float = if (start >= 1f) 1f else ((to.arrival.shown() - start) / (1f - start)).coerceIn(0f, 1f)

    /** Cuánto se ve la que viaja. */
    fun alpha(): Float {
        if (!ready) return 0f
        val t = progress()
        val leaving = if (takeoff > 0f) t / takeoff else 1f
        return minOf(leaving, (1f - t) / (1f - landing)).coerceIn(0f, 1f)
    }

    private companion object {
        const val SETTLED = 0.97f
        const val VEIL = 0.2f
    }
}

/** Dónde está una portada que viaja. */
enum class CoverRole {
    /** En una lista o cuadrícula. */
    LIST,

    /** Arriba de la pantalla que abre. */
    HEADER,

    /** Arriba y con un degradado encima: el viaje se funde con ella para que el degradado no salga de golpe. */
    VEILED_HEADER,
}

/** Una pantalla mientras aparece: [entering] y cuánto se ve ya ([shown], 0–1). */
class ScreenArrival(val entering: () -> Boolean, val shown: () -> Float)

/** null en Modo Eco, vistas previas y pruebas: nada viaja. */
val LocalCoverTravel = staticCompositionLocalOf<CoverTravel?> { null }

/** La pone cada destino de navegación (`screen`). */
val LocalScreenArrival = compositionLocalOf<ScreenArrival?> { null }

/**
 * Anota esta portada para que viaje. [key] es la misma en la lista y en la pantalla que abre ("album/12") y [role] dice
 * cuál de las dos es. [art] son las imágenes que dibuja (varias: collage).
 */
@Composable
fun Modifier.travellingCover(key: String, art: List<String>, shape: CornerBasedShape, role: CoverRole = CoverRole.LIST): Modifier {
    val travel = LocalCoverTravel.current
    val arrival = LocalScreenArrival.current
    if (travel == null || arrival == null || art.isEmpty()) return this
    return this then CoverElement(travel, arrival, key, art, shape, role)
}

private data class CoverElement(
    val travel: CoverTravel,
    val arrival: ScreenArrival,
    val key: String,
    val art: List<String>,
    val shape: CornerBasedShape,
    val role: CoverRole,
) : ModifierNodeElement<CoverNode>() {
    override fun create() = CoverNode(travel, arrival, key, art, shape, role)

    override fun update(node: CoverNode) {
        node.arrival = arrival
        node.key = key
        node.art = art
        node.shape = shape
        node.role = role
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "travellingCover"
        properties["key"] = key
    }
}

internal class CoverNode(
    private val travel: CoverTravel,
    var arrival: ScreenArrival,
    var key: String,
    var art: List<String>,
    var shape: CornerBasedShape,
    var role: CoverRole,
) : Modifier.Node(),
    LayoutAwareModifierNode,
    DrawModifierNode {
    var place: LayoutCoordinates? = null
        private set
    private var placedBefore = false

    val header: Boolean get() = role != CoverRole.LIST

    fun cornerPx(): Float = place?.let { shape.topStart.toPx(it.size.toSize(), requireDensity()) } ?: 0f

    override fun onAttach() = travel.enter(this)

    override fun onDetach() {
        travel.leave(this)
        place = null
        placedBefore = false
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        place = coordinates
        if (placedBefore) return
        placedBefore = true
        if (arrival.entering()) travel.arrive(this)
    }

    override fun ContentDrawScope.draw() {
        if (!travel.hides(this@CoverNode)) drawContent()
    }
}
