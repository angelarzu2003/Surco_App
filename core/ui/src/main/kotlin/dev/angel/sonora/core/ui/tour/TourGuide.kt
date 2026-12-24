package dev.angel.sonora.core.ui.tour

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.performance.LocalEcoMode

/** Lo que el paseo guiado sabe señalar: solo cosas que estrena esta versión. */
enum class TourSpot { QUICK_DOWNLOAD, QUICK_ACCESS, YEAR, LYRICS, KEEP_CHARGING, WHATS_NEW }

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

    /** Lo que Inicio tiene para señalar esta vez; null si todavía no termina de cargar. */
    var atHome: Set<TourSpot>? by mutableStateOf(null)

    /** Terminó el paseo e Inicio quedó a media lista: debe volver arriba. */
    var rewindHome: Boolean by mutableStateOf(false)

    fun pointAt(spot: TourSpot) {
        target = spot
        place = null
    }

    fun finish() {
        target = null
        place = null
        rewindHome = true
    }

    internal fun placed(spot: TourSpot, bounds: Rect) {
        if (spot == target && !bounds.isEmpty) place = bounds
    }
}

val LocalTourGuide = staticCompositionLocalOf<TourGuide?> { null }

/** Se puede señalar en el paseo. Fuera de él no mide ni escucha nada. */
@Composable
fun Modifier.tourSpot(spot: TourSpot): Modifier {
    val guide = LocalTourGuide.current
    if (guide?.target != spot) return this
    return onGloballyPositioned { guide.placed(spot, it.boundsInRoot()) }
}

/** Cuando el paseo busca algo de esta lista, baja hasta ello. [keys]: en qué elemento está cada cosa. */
@Composable
fun ScrollToTourSpot(list: LazyListState, keys: Map<TourSpot, Any>) {
    val key = LocalTourGuide.current?.target?.let(keys::get) ?: return
    val eco = LocalEcoMode.current
    val margin = with(LocalDensity.current) { TOP_MARGIN.toPx() }
    LaunchedEffect(list, key) {
        val item = list.find(key) ?: return@LaunchedEffect
        val distance = item.offset - margin
        if (eco) list.scrollBy(distance) else list.animateScrollBy(distance)
    }
}

/** Una lista perezosa solo conoce lo que tiene a la vista: baja por tramos hasta dar con [key] y, si no, desde arriba. */
private suspend fun LazyListState.find(key: Any): LazyListItemInfo? = searchDown(key) ?: run {
    scrollToItem(0)
    searchDown(key)
}

private suspend fun LazyListState.searchDown(key: Any): LazyListItemInfo? {
    while (true) {
        layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.let { return it }
        if (!canScrollForward) return null
        scrollBy(layoutInfo.viewportSize.height * SEARCH_STEP)
    }
}

/** Lo que queda libre arriba de lo señalado. */
private val TOP_MARGIN = 32.dp
private const val SEARCH_STEP = 0.7f
