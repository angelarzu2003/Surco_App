package dev.angel.sonora.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import dev.angel.sonora.core.ui.flight.FlightSpot
import dev.angel.sonora.core.ui.flight.LocalArtworkFlight
import dev.angel.sonora.core.ui.theme.Dimens

/**
 * Le dice al viaje de la portada dónde queda la grande. Se mide dentro del reproductor ya abierto: mientras sube, su
 * lugar en la ventana cambia en cada cuadro. Con la letra abierta no hay portada y no hay viaje.
 */
@Composable
internal fun playerSpot(scale: () -> Float): Modifier {
    val flight = LocalArtworkFlight.current ?: return Modifier
    val corner = with(LocalDensity.current) { Dimens.PlayerArtworkCorner.toPx() }
    DisposableEffect(flight) { onDispose { flight.player = null } }
    return Modifier.onGloballyPositioned { coordinates ->
        val root = flight.playerRoot?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        flight.playerScale = scale
        flight.player = FlightSpot(root.localBoundingBoxOf(coordinates, clipBounds = false), corner)
    }
}
