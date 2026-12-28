package dev.angel.sonora.feature.home.holidays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.feature.home.R

/** Quitar la nieve mientras cae: arriba, junto a buscar y ajustes. Antes flotaba en medio de la pantalla, encima de la música. */
@Composable
internal fun RowScope.SnowButton(greeting: HolidayGreeting) {
    val messenger = LocalMessenger.current
    val removed = stringResource(R.string.snow_removed)
    val undo = stringResource(R.string.snow_undo)
    AnimatedVisibility(greeting.snow, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
        LiquidIconButton(
            SnowOff,
            stringResource(R.string.snow_remove),
            onClick = {
                greeting.onSnowWanted(false)
                messenger.show(removed, undo) { greeting.onSnowWanted(true) }
            },
        )
    }
}

private const val SIDE = 24f

/** De la raya hacia cada lado, lo que se le quita al copo para que se distinga. */
private const val GAP = 2.7f
private const val EDGE = 3.6f
private const val LINE = 1.9f

/** El copo tachado, como los íconos "apagado" de Material (que no tiene este). */
private val SnowOff: ImageVector by lazy {
    ImageVector.Builder("SnowOff", SIDE.dp, SIDE.dp, SIDE, SIDE).apply {
        addGroup(
            clipPathData = PathData {
                moveTo(GAP, 0f)
                lineTo(SIDE, 0f)
                lineTo(SIDE, SIDE - GAP)
                close()
                moveTo(0f, GAP)
                lineTo(SIDE - GAP, SIDE)
                lineTo(0f, SIDE)
                close()
            },
        )
        Icons.Rounded.AcUnit.root.filterIsInstance<VectorPath>().forEach { addPath(it.pathData, fill = it.fill) }
        clearGroup()
        addPath(
            PathData {
                moveTo(EDGE, EDGE)
                lineTo(SIDE - EDGE, SIDE - EDGE)
            },
            stroke = SolidColor(Color.Black),
            strokeLineWidth = LINE,
            strokeLineCap = StrokeCap.Round,
        )
    }.build()
}
