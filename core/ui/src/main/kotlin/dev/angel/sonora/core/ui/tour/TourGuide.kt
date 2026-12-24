package dev.angel.sonora.core.ui.tour

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

/** Lo que el paseo guiado sabe señalar. */
enum class TourSpot { RECOMMENDATIONS, CLEAN_NAMES, RESTORE_NAMES, VIDEOS }

/**
 * Une el paseo guiado con las pantallas, que no se conocen entre sí: él pide una cosa ([pointAt]) y la pantalla que la
 * tiene la pone a la vista ([ScrollToTourSpot]) y dice dónde quedó ([tourSpot]).
 */
@Stable
class TourGuide {
    /** Lo que se señala ahora; null fuera del paseo. */
    var target: TourSpot? by mutableStateOf(null)
        private set

    /** Dónde está lo señalado, en px de la ventana; null mientras no se vea. */
    var place: Rect? by mutableStateOf(null)
        private set

    /** Lo señalado ya existe en la lista, aunque siga fuera de la vista. */
    private var attached by mutableStateOf(false)
    internal val requester = BringIntoViewRequester()

    fun pointAt(spot: TourSpot) = aim(spot)

    fun finish() = aim(null)

    private fun aim(spot: TourSpot?) {
        target = spot
        place = null
        attached = false
    }

    internal fun placed(spot: TourSpot, at: LayoutCoordinates) {
        if (spot != target) return
        attached = true
        val bounds = at.boundsInRoot()
        if (!bounds.isEmpty) place = bounds
    }

    /**
     * Lo sube hasta [margin] px del principio de su lista, que mide [viewport] px: debajo queda sitio para el cuadro,
     * también con la letra muy grande.
     */
    internal suspend fun raise(margin: Float, viewport: Int) {
        snapshotFlow { attached }.first { it }
        requester.bringIntoView(Rect(0f, -margin, 1f, viewport - margin))
    }
}

val LocalTourGuide = staticCompositionLocalOf<TourGuide?> { null }

/** Se puede señalar en el paseo. Fuera de él no mide ni escucha nada. */
@Composable
fun Modifier.tourSpot(spot: TourSpot): Modifier {
    val guide = LocalTourGuide.current
    if (guide?.target != spot) return this
    return bringIntoViewRequester(guide.requester).onGloballyPositioned { guide.placed(spot, it) }
}

/** Cuando el paseo busca algo de esta lista, baja hasta ello. [keys]: en qué elemento está cada cosa. */
@Composable
fun ScrollToTourSpot(list: LazyListState, keys: Map<TourSpot, Any>) {
    val guide = LocalTourGuide.current ?: return
    val spot = guide.target ?: return
    val key = keys[spot] ?: return
    val margin = with(LocalDensity.current) { TOP_MARGIN.toPx() }
    LaunchedEffect(list, spot) { if (list.find(key)) guide.raise(margin, list.layoutInfo.viewportSize.height) }
}

/** Una lista perezosa solo conoce lo que tiene a la vista: baja por tramos hasta dar con [key] y, si no, desde arriba. */
private suspend fun LazyListState.find(key: Any): Boolean {
    if (searchDown(key)) return true
    scrollToItem(0)
    return searchDown(key)
}

private suspend fun LazyListState.searchDown(key: Any): Boolean {
    while (true) {
        if (layoutInfo.visibleItemsInfo.any { it.key == key }) return true
        if (!canScrollForward) return false
        scrollBy(layoutInfo.viewportSize.height * SEARCH_STEP)
    }
}

/** Lo que queda libre arriba de lo señalado. */
private val TOP_MARGIN = 32.dp
private const val SEARCH_STEP = 0.7f
