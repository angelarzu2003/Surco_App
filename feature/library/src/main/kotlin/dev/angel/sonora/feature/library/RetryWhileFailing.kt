package dev.angel.sonora.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.delay

/**
 * Si la lista no se pudo leer (el teléfono lleno), lo intenta cada pocos segundos hasta que se pueda: enseñarla vacía
 * parecería que se borró la música. Un intento que falla enseguida no alcanza a verse como "cargando", así que hay que
 * repetir aquí: si no, se quedaba en el primero (prueba del 24/12/2026).
 */
@Composable
internal fun RetryWhileFailing(songs: LazyPagingItems<*>) {
    if (songs.loadState.refresh !is LoadState.Error) return
    LaunchedEffect(Unit) {
        while (true) {
            delay(READ_AGAIN_MS)
            songs.refresh()
        }
    }
}

private const val READ_AGAIN_MS = 3_000L
