package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot

/**
 * Mientras se arrastra una fila para cambiarla de lugar ([dragging]), no sube por encima de [minTopInRoot] (en píxeles
 * de la ventana): no tapa la portada ni el título de la lista. La biblioteca de reordenar mueve la fila con una capa
 * gráfica y no deja ponerle límites; aquí se mide en cada cuadro dónde quedó y, si pasó el límite, se dibuja justo en
 * él. El orden no cambia: la biblioteca nunca la deja antes de la primera canción.
 */
@Composable
fun StayBelowWhileDragging(dragging: Boolean, minTopInRoot: () -> Float, content: @Composable () -> Unit) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var frame by remember { mutableLongStateOf(0L) }
    // La capa de la biblioteca se mueve sin volver a dibujar la fila: se fuerza un dibujo por cuadro mientras dura.
    LaunchedEffect(dragging) {
        while (dragging) withFrameNanos { frame = it }
    }
    Box(
        Modifier
            .onPlaced { coordinates[0] = it }
            .drawWithContent {
                frame.let { } // se lee para redibujar en cada cuadro
                val placed = coordinates[0]
                val shift = if (dragging && placed != null && placed.isAttached) {
                    (minTopInRoot() - placed.positionInRoot().y).coerceAtLeast(0f)
                } else {
                    0f
                }
                if (shift == 0f) drawContent() else translate(top = shift) { this@drawWithContent.drawContent() }
            },
    ) { content() }
}
