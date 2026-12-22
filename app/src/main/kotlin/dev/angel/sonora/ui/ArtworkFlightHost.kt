package dev.angel.sonora.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.ui.flight.ArtworkFlight
import dev.angel.sonora.core.ui.flight.FlyingArtwork
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.feature.player.PlayerSheetState
import dev.angel.sonora.feature.player.PlayerViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** El viaje de la portada (ver [ArtworkFlight]): lo mueven el reproductor y la tarjeta de Inicio. */
@Composable
internal fun rememberArtworkFlight(sheet: PlayerSheetState): ArtworkFlight {
    val flight = remember(sheet) { ArtworkFlight { sheet.progress.value } }
    val eco = LocalEcoMode.current
    SideEffect { flight.enabled = !eco }
    LaunchedEffect(flight) {
        val openedAt = SystemClock.uptimeMillis()
        snapshotFlow { flight.heroOnScreen }.collectLatest { onScreen ->
            // Al abrir la app la portada ya aparece en su lugar, sin viajar desde un mini reproductor que nadie vio.
            flight.dockTo(toHero = onScreen, animate = SystemClock.uptimeMillis() - openedAt > SETTLE_MS)
        }
    }
    return flight
}

/** Aparte, para que los cambios del reproductor no recompongan toda la estructura de la app. */
@Composable
internal fun FlyingArtworkLayer(flight: ArtworkFlight, player: PlayerViewModel) {
    val artwork by remember(player) { player.state.map { it.current?.artworkUri }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(null)
    FlyingArtwork(flight, artwork)
}

private const val SETTLE_MS = 2_500L
