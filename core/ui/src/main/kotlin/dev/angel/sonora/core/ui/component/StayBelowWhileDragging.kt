package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot

/**
 * Mientras se arrastra una fila para cambiarla de lugar ([dragging]) y mientras regresa a su lugar al soltarla, no sube
 * por encima de [minTopInRoot] (en píxeles de la ventana): nunca pasa arriba de los botones Reproducir/Aleatorio ni tapa
 * la portada. La biblioteca de reordenar mueve la fila con una capa gráfica y no deja ponerle límites; aquí se mide en
 * cada cuadro dónde quedó y, si pasó el límite, se dibuja justo en él. El orden no cambia: la biblioteca nunca la deja
 * antes de la primera canción.
 *
 * Al soltar, la biblioteca la anima desde donde estaba el dedo (aunque se viera más abajo) hasta su lugar: sin el límite
 * en esa animación se veía saltar hasta la portada y volver (reporte del dueño, 2.0.32).
 *
 * [onLimit] dice, en cada cuadro del arrastre, si la fila quedó topada en el límite (el dedo arriba de los botones): con
 * un tirón rápido la fila no pasa por encima de las demás y la biblioteca no la mueve; quien la usa la manda de primera.
 */
@Composable
fun StayBelowWhileDragging(
    dragging: Boolean,
    minTopInRoot: () -> Float,
    onLimit: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val draggingNow by rememberUpdatedState(dragging)
    val report by rememberUpdatedState(onLimit)
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var frame by remember { mutableLongStateOf(0L) }
    var limited by remember { mutableStateOf(false) }
    // La capa de la biblioteca se mueve sin volver a dibujar la fila: se fuerza un dibujo por cuadro mientras dura el
    // arrastre y un poco después (lo que tarda en regresar a su lugar).
    LaunchedEffect(dragging) {
        if (dragging) {
            limited = true
            while (true) withFrameNanos { frame = it }
        } else if (limited) {
            var now = withFrameNanos { it }
            val until = now + SETTLE_NANOS
            while (now < until) {
                now = withFrameNanos { it }
                frame = now
            }
            limited = false
        }
    }
    Box(
        Modifier
            .onPlaced { coordinates[0] = it }
            .drawWithContent {
                frame.let { } // se lee para redibujar en cada cuadro
                val placed = coordinates[0]
                val shift = if (limited && placed != null && placed.isAttached) {
                    (minTopInRoot() - placed.positionInRoot().y).coerceAtLeast(0f)
                } else {
                    0f
                }
                if (draggingNow) report(shift > 0f)
                if (shift == 0f) drawContent() else translate(top = shift) { this@drawWithContent.drawContent() }
            },
    ) { content() }
}

/** Lo que tarda la fila en volver a su lugar al soltarla, con margen. */
private const val SETTLE_NANOS = 600_000_000L
