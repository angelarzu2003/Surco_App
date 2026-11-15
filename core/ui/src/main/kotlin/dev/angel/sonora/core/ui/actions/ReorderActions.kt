package dev.angel.sonora.core.ui.actions

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import dev.angel.sonora.core.ui.R

/**
 * "Bloquear el orden de las listas" (Ajustes → Biblioteca): en las listas, "Me gusta" y la cola no se puede arrastrar
 * (ni manteniendo pulsada la canción ni con el asa), para no cambiar el orden sin querer al desplazarse. El orden se
 * sigue pudiendo cambiar a propósito desde el menú de la canción ([moveActions]).
 */
val LocalReorderLocked = staticCompositionLocalOf { false }

/** Función oculta "Videos de YouTube" (Ajustes → Avanzado): si está encendida, Inicio muestra su botón. */
val LocalVideosEnabled = staticCompositionLocalOf { false }

/** Hay una versión nueva: Inicio muestra el botón "Actualizar" a la vista aunque el cuadro se haya dejado para más tarde. */
class PendingUpdate(val version: String, val open: () -> Unit)

/** null si no hay versión nueva (o no se pudo revisar). */
val LocalPendingUpdate = staticCompositionLocalOf<PendingUpdate?> { null }

/** Las opciones para mover una canción de la posición [index] (de 0 a [lastIndex]) dentro de su lista. */
fun interface MoveActions {
    fun forPosition(index: Int, lastIndex: Int, moveTo: (Int) -> Unit): List<MenuAction>
}

/** Subir, bajar, al principio y al final: solo las que tienen sentido para esa posición. */
@Composable
fun moveActions(): MoveActions {
    val top = stringResource(R.string.action_move_to_top)
    val up = stringResource(R.string.action_move_up)
    val down = stringResource(R.string.action_move_down)
    val bottom = stringResource(R.string.action_move_to_bottom)
    return MoveActions { index, lastIndex, moveTo ->
        listOfNotNull(
            MenuAction(top, Icons.Rounded.VerticalAlignTop) { moveTo(0) }.takeIf { index > 1 },
            MenuAction(up, Icons.Rounded.ArrowUpward) { moveTo(index - 1) }.takeIf { index > 0 },
            MenuAction(down, Icons.Rounded.ArrowDownward) { moveTo(index + 1) }.takeIf { index < lastIndex },
            MenuAction(bottom, Icons.Rounded.VerticalAlignBottom) { moveTo(lastIndex) }.takeIf { index < lastIndex - 1 },
        )
    }
}
