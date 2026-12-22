package dev.angel.sonora.core.ui.flight

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.DpSize
import dev.angel.sonora.core.ui.component.CollageArtwork
import kotlinx.coroutines.flow.first

/** La portada que va de una pantalla a otra (ver [CoverTravel]). Va encima de las pantallas y no recibe toques. */
@Composable
fun TravellingCover(travel: CoverTravel, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().onPlaced { travel.root = it }.clearAndSetSemantics {}) {
        travel.trip?.let { trip -> Trip(travel, trip) }
    }
}

@Composable
private fun Trip(travel: CoverTravel, trip: CoverTrip) {
    // Al tamaño con que ya se veía: es la imagen que está en memoria, así que sale desde el primer cuadro.
    val density = LocalDensity.current
    val size = remember(trip) { travel.spot(trip.from)?.bounds?.size?.let { with(density) { DpSize(it.width.toDp(), it.height.toDp()) } } }
    LaunchedEffect(trip) {
        // Un cuadro para componerla y otro para dibujarla, antes de esconder las de las pantallas.
        repeat(2) { withFrameNanos {} }
        trip.depart()
        snapshotFlow { trip.to.arrival.entering() }.first { entering -> !entering }
        travel.finish(trip)
    }
    if (size == null) return
    val path = remember(trip) { Path(travel, trip) }
    Box(Modifier.size(size).graphicsLayer { place(path) }) {
        CollageArtwork(trip.from.art, contentDescription = null, modifier = Modifier.matchParentSize(), shape = RectangleShape)
    }
}

/** De dónde a dónde: se lee en cada cuadro porque las dos pantallas también se están deslizando. */
private class Path(private val travel: CoverTravel, private val trip: CoverTrip) {
    private var from: FlightSpot? = null
    private var to: FlightSpot? = null

    fun spot(): FlightSpot? {
        from = travel.spot(trip.from) ?: from
        to = travel.spot(trip.to) ?: to
        return to?.let { from?.towards(it, trip.progress()) }
    }

    fun alpha(): Float = trip.alpha()
}

private fun GraphicsLayerScope.place(path: Path) {
    val spot = path.spot()
    if (spot == null || size.width <= 0f || size.height <= 0f) {
        alpha = 0f
        return
    }
    alpha = path.alpha()
    val scale = spot.bounds.width / size.width
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = scale
    scaleY = scale
    translationX = spot.bounds.left
    translationY = spot.bounds.top
    shape = RoundedCornerShape(spot.cornerPx / scale.coerceAtLeast(MIN_SCALE))
    clip = true
}

private const val MIN_SCALE = 0.01f
