package dev.angel.sonora.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import dev.angel.sonora.core.domain.model.PlaybackState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest

/**
 * Cierra el reproductor abierto que se quedó sin canción: se quitó la última de la cola, o al volver desde Recientes la
 * cola guardada ya no existe. Antes quedaba una pantalla vacía ("Artista desconocido", 0:00).
 */
@Composable
internal fun CloseEmptyPlayer(state: Flow<PlaybackState>, open: Boolean, onClose: () -> Unit) {
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(state, open) {
        if (!open) return@LaunchedEffect
        state.awaitEmpty()
        close()
    }
}

/** Termina cuando no hay canción. Al abrir la app la cola guardada tarda un poco en volver: esa primera espera es más larga. */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun Flow<PlaybackState>.awaitEmpty() {
    var wait = QUEUE_RETURNS_MS
    map { it.current != null }
        .distinctUntilChanged()
        .mapLatest { hasSong ->
            if (hasSong) wait = QUEUE_CHANGES_MS else delay(wait)
            !hasSong
        }
        .first { empty -> empty }
}

private const val QUEUE_RETURNS_MS = 4_000L

/** Lo que podría tardar en cambiarse una cola por otra. */
private const val QUEUE_CHANGES_MS = 400L
