package dev.angel.sonora.feature.player

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.theme.Dimens

/**
 * La cola como panel que sube desde abajo del reproductor. Igual que el reproductor, sigue al dedo cuadro a cuadro:
 * [state] va de 0 (escondida) a 1 (abierta), se puede detener a medio camino y al soltar termina con la velocidad del
 * gesto. Para cerrarla se arrastra hacia abajo desde cualquier parte (la lista, ya en su inicio, baja el panel), se
 * toca arriba de ella o se usa "atrás".
 *
 * Todo se mueve en la fase de dibujo (graphicsLayer): arrastrar no recompone la lista.
 */
@Composable
internal fun QueuePanel(state: PlayerSheetState, content: @Composable (NestedScrollConnection) -> Unit) {
    val connection = remember(state) { QueueScrollConnection(state) }
    val statusBars = WindowInsets.statusBars
    // Se mide siempre (aunque esté cerrada): el primer arrastre ya necesita saber cuánto recorre el panel.
    Box(Modifier.fillMaxSize().panelInsets(statusBars).onSizeChanged { state.travelPx = it.height.toFloat().coerceAtLeast(1f) })
    if (!state.isVisible) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = state.progress.value * SCRIM_ALPHA }
            .background(Color.Black)
            .pointerInput(state) { detectTapGestures { state.animateTo(false) } }
            .dragPanel(state),
    )
    Column(
        Modifier
            .fillMaxSize()
            .panelInsets(statusBars)
            .graphicsLayer { translationY = (1f - state.progress.value) * size.height }
            .clip(RoundedCornerShape(topStart = Dimens.GlassCorner, topEnd = Dimens.GlassCorner))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .dragPanel(state)
            .testTag(QUEUE_PANEL_TAG),
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(width = 32.dp, height = 4.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = HANDLE_ALPHA), CircleShape),
            )
        }
        content(connection)
    }
}

/** El panel llega casi hasta arriba: deja libre la barra de estado y un respiro para ver que es una hoja. */
private fun Modifier.panelInsets(statusBars: WindowInsets): Modifier = windowInsetsPadding(statusBars).padding(top = PANEL_TOP_GAP)

/**
 * Arrastrar el panel (o el velo de arriba) lo mueve con el dedo. La velocidad se calcula con el recorrido del dedo y
 * no con su posición dentro del panel, que se mueve junto con él.
 */
private fun Modifier.dragPanel(state: PlayerSheetState): Modifier = pointerInput(state) {
    val tracker = VelocityTracker()
    var y = 0f
    detectVerticalDragGestures(
        onDragStart = {
            y = 0f
            tracker.resetTracking()
        },
        onDragEnd = { state.settle(tracker.calculateVelocity().y) },
        onDragCancel = { state.settle(0f) },
    ) { change, dy ->
        change.consume()
        y += dy
        tracker.addPosition(change.uptimeMillis, Offset(0f, y))
        state.dragBy(dy)
    }
}

/**
 * La lista y el panel se reparten el gesto, como en las hojas de Material. Al soltar, la velocidad sale de lo que se
 * movió el panel: la que calcula la lista sale casi en cero porque la lista viaja con el dedo, y un movimiento rápido
 * hacia abajo no cerraba.
 */
private class QueueScrollConnection(private val state: PlayerSheetState) : NestedScrollConnection {
    private val tracker = VelocityTracker()
    private var dragged = 0f

    // A medio abrir, subir el dedo termina de abrir el panel antes de mover la lista.
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y >= 0f || state.progress.value >= 1f) return Offset.Zero
        drag(available.y)
        return Offset(0f, available.y)
    }

    // Con la lista ya en su inicio, lo que no pudo bajar baja el panel.
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
        drag(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val velocity = tracker.calculateVelocity().y
        tracker.resetTracking()
        dragged = 0f
        if (state.progress.value >= 1f) return Velocity.Zero
        state.settle(velocity)
        return available
    }

    private fun drag(dy: Float) {
        dragged += dy
        tracker.addPosition(SystemClock.uptimeMillis(), Offset(0f, dragged))
        state.dragBy(dy)
    }
}

internal const val QUEUE_PANEL_TAG = "queue-panel"
private val PANEL_TOP_GAP = 8.dp
private const val SCRIM_ALPHA = 0.45f
private const val HANDLE_ALPHA = 0.4f
