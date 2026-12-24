package dev.angel.sonora.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.angel.sonora.R
import dev.angel.sonora.core.ui.actions.withTouch
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.rememberMarqueeEnabled
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.tour.TourGuide
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * El paseo por la app: cambia solo de pantalla ([goTo]), oscurece todo menos una cosa nueva y la explica en un cuadro con
 * "Siguiente". Mientras dura solo responden los botones del cuadro, así que no se cambia ni suena nada sin querer. Atrás
 * vuelve una parada y, en la primera, a las páginas ([onBack]).
 */
@Composable
internal fun GuidedTour(guide: TourGuide, hasSong: () -> Boolean, goTo: (TourPlace) -> Unit, onBack: () -> Unit, onDone: () -> Unit) {
    var stops by remember { mutableStateOf<List<TourStop>?>(null) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val stop = stops?.getOrNull(index)
    var ready by remember(stop) { mutableStateOf(false) }
    val open by rememberUpdatedState(goTo)

    LaunchedEffect(guide) {
        open(TourPlace.HOME)
        val atHome = withTimeoutOrNull(HOME_WAIT_MS) { snapshotFlow { guide.atHome }.filterNotNull().first() }
        stops = stopsFor(atHome.orEmpty(), hasSong())
    }
    LaunchedEffect(stop) {
        if (stop == null) return@LaunchedEffect
        guide.pointAt(stop.spot)
        open(stop.place)
        // Si no aparece (una lista que cambió mientras tanto), esa parada se quita y sigue la siguiente.
        if (withTimeoutOrNull(FIND_MS) { guide.awaitStill() } != null) ready = true else stops = stops.orEmpty() - stop
    }
    val finished = stops?.let { index > it.lastIndex } == true
    LaunchedEffect(finished) { if (finished) onDone() }
    DisposableEffect(guide) { onDispose { guide.finish() } }
    // Se vuelve a registrar en cada parada: el de una pantalla recién abierta quedaría por delante de este.
    key(stop, ready) { BackHandler { if (index > 0) index-- else onBack() } }

    val moving = !LocalEcoMode.current && rememberMarqueeEnabled()
    val shown = remember(stop) { Animatable(0f) }
    LaunchedEffect(stop, ready) { if (ready) if (moving) shown.animateTo(1f, tween(OPEN_MS)) else shown.snapTo(1f) }
    Box(Modifier.fillMaxSize()) {
        Spotlight(hole = { guide.place.takeIf { ready } }, shown = { shown.value }, pulsing = moving && ready)
        val hole = guide.place
        if (stop != null && ready && hole != null) {
            val total = stops.orEmpty().size
            BesideHole(hole, Modifier.graphicsLayer { alpha = shown.value }) {
                StopCard(stop, index + 1, total, onNext = { if (index + 1 < total) index++ else onDone() }, onSkip = onDone)
            }
        }
    }
}

/** Espera a que lo señalado se quede quieto: mientras entra la pantalla o baja la lista cambia de sitio. */
private suspend fun TourGuide.awaitStill() {
    while (true) {
        val before = place
        delay(STILL_MS)
        if (before != null && before == place) return
    }
}

/** El velo con un hueco en lo señalado y su aro. Se queda con todos los toques. */
@Composable
private fun Spotlight(hole: () -> Rect?, shown: () -> Float, pulsing: Boolean) {
    val accent = MaterialTheme.colorScheme.primary
    val veil = remember { Path() }
    val pulse = if (pulsing) {
        rememberInfiniteTransition(label = "aro")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(PULSE_MS, easing = LinearOutSlowInEasing)), label = "latido")
    } else {
        null
    }
    Canvas(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures() }) {
        val frame = hole()?.let { framed(it) }
        veil.rewind()
        veil.fillType = PathFillType.EvenOdd
        veil.addRect(size.toRect())
        frame?.let { veil.addRoundRect(RoundRect(it, corner(it))) }
        drawPath(veil, Color.Black.copy(alpha = VEIL_ALPHA))
        if (frame == null) return@Canvas
        drawRing(frame, accent.copy(alpha = shown()), RING.toPx())
        pulse?.value?.let { drawRing(frame.inflate(PULSE_GROWTH.toPx() * it), accent.copy(alpha = PULSE_ALPHA * (1f - it)), RING.toPx()) }
    }
}

private fun DrawScope.drawRing(frame: Rect, color: Color, width: Float) =
    drawRoundRect(color, frame.topLeft, frame.size, corner(frame), Stroke(width))

/** El hueco: un poco más grande que lo señalado, sin salirse de la pantalla. */
private fun DrawScope.framed(place: Rect): Rect {
    val edge = HOLE_EDGE.toPx()
    return place.inflate(HOLE_PADDING.toPx()).intersect(Rect(edge, edge, size.width - edge, size.height - edge))
}

/** Redondo en un botón y con la esquina de las tarjetas en lo grande. */
private fun Density.corner(frame: Rect) = CornerRadius(minOf(HOLE_CORNER.toPx(), frame.minDimension / 2))

/** Coloca el cuadro junto al hueco, con su flecha apuntándole (ver [cardSpot]). */
@Composable
private fun BesideHole(hole: Rect, modifier: Modifier, card: @Composable () -> Unit) {
    val insets = WindowInsets.safeDrawing
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    Layout(
        content = {
            Box { card() }
            Box(Modifier.size(ARROW).rotate(DIAMOND).background(surface, RoundedCornerShape(ARROW_CORNER)))
        },
        modifier = modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val margin = CARD_MARGIN.roundToPx()
        val left = insets.getLeft(this, LayoutDirection.Ltr) + margin
        val right = constraints.maxWidth - insets.getRight(this, LayoutDirection.Ltr) - margin
        val top = insets.getTop(this) + margin
        val bottom = constraints.maxHeight - insets.getBottom(this) - margin
        val width = (right - left).coerceIn(0, MAX_CARD.roundToPx())
        val body = measurables[0].measure(Constraints(width, width, 0, (bottom - top).coerceAtLeast(0)))
        val arrow = measurables[1].measure(Constraints())
        val spot = cardSpot(hole, body.height.toFloat(), CARD_GAP.toPx(), top.toFloat(), bottom.toFloat())
        layout(constraints.maxWidth, constraints.maxHeight) {
            val x = if (spot.arrow != null) {
                (hole.center.x.roundToInt() - body.width / 2).coerceIn(left, (right - body.width).coerceAtLeast(left))
            } else {
                // No cabe ni arriba ni abajo (teléfono acostado): al lado contrario, para no tapar lo que señala.
                if (hole.center.x > constraints.maxWidth * RIGHT_HALF) left else right - body.width
            }
            val y = spot.top.roundToInt()
            body.place(x, y)
            val tip = CARD_CORNER.roundToPx() + arrow.width / 2
            val arrowX = hole.center.x.roundToInt().coerceIn(x + tip, x + body.width - tip) - arrow.width / 2
            // Medio rombo asoma del cuadro; va encima para tapar su borde.
            when (spot.arrow) {
                CardSpot.Arrow.UP -> arrow.place(arrowX, y - arrow.height / 2 + 1)
                CardSpot.Arrow.DOWN -> arrow.place(arrowX, y + body.height - arrow.height / 2 - 1)
                null -> Unit
            }
        }
    }
}

@Composable
private fun StopCard(stop: TourStop, number: Int, total: Int, onNext: () -> Unit, onSkip: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(CARD_CORNER)
    val last = number == total
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .border(1.dp, colors.onSurface.copy(alpha = BORDER_ALPHA), shape)
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, top = 18.dp, end = 16.dp, bottom = 14.dp),
    ) {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.guide_step, stringResource(stop.place.label), number, total),
                style = MaterialTheme.typography.labelLarge,
                color = colors.primary,
            )
            Text(
                stringResource(stop.title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(stop.text), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            if (last) Spacer(Modifier) else TextButton(onSkip) { Text(stringResource(R.string.tour_skip), color = colors.onSurfaceVariant) }
            // El vidrio refractaría la pantalla de atrás sin su velo: aquí el botón va liso.
            CompositionLocalProvider(LocalBackdrop provides null) {
                PrimaryButton(withTouch(action = onNext)) {
                    Text(stringResource(if (last) R.string.guide_done else R.string.tour_next), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private const val HOME_WAIT_MS = 1_500L
private const val FIND_MS = 3_000L
private const val STILL_MS = 90L
private const val OPEN_MS = 240
private const val PULSE_MS = 1_500
private const val VEIL_ALPHA = 0.74f
private const val PULSE_ALPHA = 0.55f
private const val BORDER_ALPHA = 0.14f
private const val DIAMOND = 45f

/** Lo que va a todo lo ancho tiene su centro en 0.5 y su texto a la izquierda: el cuadro se va a la derecha. */
private const val RIGHT_HALF = 0.55f
private val RING = 2.5.dp
private val PULSE_GROWTH = 12.dp
private val HOLE_PADDING = 6.dp
private val HOLE_EDGE = 6.dp
private val HOLE_CORNER = 28.dp
private val CARD_MARGIN = 16.dp
private val CARD_GAP = 22.dp
private val CARD_CORNER = 28.dp
private val MAX_CARD = 420.dp
private val ARROW = 18.dp
private val ARROW_CORNER = 3.dp
