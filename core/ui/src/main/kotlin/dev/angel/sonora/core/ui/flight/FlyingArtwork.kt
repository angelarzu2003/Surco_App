package dev.angel.sonora.core.ui.flight

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.component.Artwork

/**
 * La portada mientras viaja (ver [ArtworkFlight]). Está siempre lista, invisible: si se creara al empezar el viaje, el
 * primer cuadro saldría sin imagen. Va encima de todo y no recibe toques.
 */
@Composable
fun FlyingArtwork(flight: ArtworkFlight, artworkUri: String?) {
    if (!flight.enabled || artworkUri == null) return
    Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        Box(
            Modifier
                .size(BASE)
                .graphicsLayer {
                    val spot = if (flight.flying) flight.spot() else null
                    if (spot == null || size.width <= 0f) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    alpha = 1f
                    val scale = spot.bounds.width / size.width
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = spot.bounds.left
                    translationY = spot.bounds.top
                    // Las esquinas se dibujan antes de escalar: se compensa para que midan lo que deben.
                    shape = RoundedCornerShape(spot.cornerPx / scale)
                    clip = true
                },
        ) {
            Artwork(artworkUri, contentDescription = null, modifier = Modifier.matchParentSize(), shape = RectangleShape)
        }
    }
}

/** Tamaño con que se dibuja; al viajar solo se escala. */
private val BASE = 320.dp
