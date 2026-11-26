package dev.angel.sonora.core.ui.component

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Barra para bajar rápido en listas largas: aparece al desplazar, se agarra y se arrastra para saltar a cualquier
 * punto (arriba el principio, abajo el final) sin tener que deslizar muchas veces. Se esconde sola al soltar y, mientras
 * está escondida, no recibe toques (no tapa los botones de las filas). [label] pone una burbuja al arrastrar (p. ej. la
 * letra en la que vas). Va dentro de un Box encima de la lista, alineada a la derecha.
 */
@Composable
fun FastScrollbar(state: LazyListState, modifier: Modifier = Modifier, label: ((Int) -> String?)? = null) {
    val target = remember(state) {
        ScrollTarget(
            total = { state.layoutInfo.totalItemsCount },
            first = { state.firstVisibleItemIndex },
            visible = { state.layoutInfo.visibleItemsInfo.size },
            scrolling = { state.isScrollInProgress },
            jump = { state.scrollToItem(it) },
        )
    }
    FastScrollbar(target, modifier, label)
}

/** Lo mismo para las cuadrículas (Listas, Álbumes y Artistas en vista de cuadros). */
@Composable
fun FastScrollbar(state: LazyGridState, modifier: Modifier = Modifier, label: ((Int) -> String?)? = null) {
    val target = remember(state) {
        ScrollTarget(
            total = { state.layoutInfo.totalItemsCount },
            first = { state.firstVisibleItemIndex },
            visible = { state.layoutInfo.visibleItemsInfo.size },
            scrolling = { state.isScrollInProgress },
            jump = { state.scrollToItem(it) },
        )
    }
    FastScrollbar(target, modifier, label)
}

private class ScrollTarget(
    val total: () -> Int,
    val first: () -> Int,
    val visible: () -> Int,
    val scrolling: () -> Boolean,
    val jump: suspend (Int) -> Unit,
)

@Composable
private fun FastScrollbar(target: ScrollTarget, modifier: Modifier, label: ((Int) -> String?)?) {
    val enough by remember { derivedStateOf { target.total() >= MIN_ITEMS } }
    if (!enough) return
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var dragIndex by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(false) }
    val scrolling = target.scrolling()
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) {
            shown = true
        } else {
            delay(HIDE_AFTER_MS)
            shown = false
        }
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, label = "barra")
    val thumbWidth by animateDpAsState(if (dragging) THUMB_DRAGGING else THUMB_IDLE, label = "grosor")
    val progress by remember {
        derivedStateOf {
            val range = (target.total() - target.visible()).coerceAtLeast(1)
            (target.first().toFloat() / range).coerceIn(0f, 1f)
        }
    }
    val color = MaterialTheme.colorScheme.primary

    BoxWithConstraints(modifier.fillMaxHeight().width(TOUCH_WIDTH)) {
        val density = LocalDensity.current
        val trackPx = constraints.maxHeight.toFloat()
        val thumbPx = with(density) { THUMB_HEIGHT.toPx() }
        val travel = (trackPx - thumbPx).coerceAtLeast(1f)
        val y = (if (dragging) dragFraction else progress) * travel
        val drag = if (shown || dragging) {
            Modifier.pointerInput(travel) {
                detectVerticalDragGestures(
                    onDragStart = {
                        dragging = true
                        dragFraction = progress
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { change, dy ->
                    change.consume()
                    dragFraction = (dragFraction + dy / travel).coerceIn(0f, 1f)
                    val index = (dragFraction * (target.total() - target.visible()).coerceAtLeast(0)).roundToInt()
                    if (index != dragIndex) {
                        dragIndex = index
                        scope.launch { target.jump(index) }
                    }
                }
            }
        } else {
            Modifier
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, y.roundToInt()) }
                .size(TOUCH_WIDTH, THUMB_HEIGHT)
                .alpha(alpha)
                .then(drag),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .size(thumbWidth, THUMB_HEIGHT)
                    .background(color, RoundedCornerShape(percent = 50)),
            )
        }
        val text = if (dragging) label?.invoke(dragIndex) else null
        if (text != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset {
                        IntOffset(
                            -with(density) {
                                BUBBLE_GAP.roundToPx()
                            },
                            (y + thumbPx / 2 - with(density) { BUBBLE.toPx() } / 2).roundToInt(),
                        )
                    }
                    .size(BUBBLE)
                    .background(color, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(text, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.headlineSmall)
            }
        }
    }
}

/** Con menos que esto la lista se recorre bien deslizando. */
private const val MIN_ITEMS = 30

/** Tiempo para alcanzar a agarrarla después de soltar la lista. */
private const val HIDE_AFTER_MS = 2_500L

/** 48 dp de ancho: lo mínimo que Android recomienda para tocar con el dedo. */
private val TOUCH_WIDTH = 48.dp
private val THUMB_HEIGHT = 72.dp
private val THUMB_IDLE = 8.dp
private val THUMB_DRAGGING = 12.dp
private val BUBBLE = 56.dp
private val BUBBLE_GAP = 56.dp
