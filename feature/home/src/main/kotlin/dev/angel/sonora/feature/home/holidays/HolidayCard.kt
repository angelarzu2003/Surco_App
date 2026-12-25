package dev.angel.sonora.feature.home.holidays

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.angel.sonora.core.ui.R as UiR
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.GlassWeight
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.glass.interactionStates
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.glass.rememberPressProgress
import dev.angel.sonora.core.ui.theme.Dimens

/** La felicitación del día, arriba de Inicio. */
@Composable
internal fun HolidayCard(holiday: Holiday, onPlayMusic: () -> Unit, onClose: () -> Unit) {
    // El vidrio del botón refracta la tarjeta, no el fondo de la app.
    val backdrop = rememberLayerBackdrop()
    val liveGlass = GlassDefaults.liveGlass()
    val look = holiday.look
    Box(
        Modifier
            .padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)
            .widthIn(max = MAX_WIDTH)
            .fillMaxWidth()
            .clip(RoundedCornerShape(Dimens.GlassCorner)),
    ) {
        Canvas(Modifier.matchParentSize().then(if (liveGlass) Modifier.layerBackdrop(backdrop) else Modifier)) {
            drawRect(Brush.linearGradient(listOf(look.top, look.bottom), Offset.Zero, Offset(size.width, size.height)))
            // El resplandor de las luces, detrás del dibujo.
            val glow = Offset(GLOW_X.toPx(), GLOW_Y.toPx())
            val light = listOf(HolidayColors.Gold.copy(alpha = GLOW_ALPHA), Color.Transparent)
            drawCircle(Brush.radialGradient(light, glow, GLOW.toPx()), GLOW.toPx(), glow)
            if (holiday == Holiday.NEW_YEAR) {
                burst(Offset(size.width - FAR_X.toPx(), size.height - FAR_Y.toPx()), FAR.toPx(), open = 1f, alpha = FAR_ALPHA)
            }
        }
        CompositionLocalProvider(LocalBackdrop provides backdrop.takeIf { liveGlass }) {
            Row(Modifier.padding(end = 16.dp)) {
                val picture = Modifier.padding(horizontal = 16.dp)
                when (holiday) {
                    Holiday.CHRISTMAS -> Ornament(picture)
                    Holiday.NEW_YEAR -> Fireworks(picture)
                }
                Column(Modifier.weight(1f).padding(top = 16.dp, bottom = 16.dp)) {
                    Text(
                        stringResource(holiday.title),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        // La ✕ va en la esquina, a la altura del título.
                        modifier = Modifier.padding(end = 28.dp),
                    )
                    Text(
                        stringResource(holiday.message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = SOFT_TEXT),
                    )
                    Spacer(Modifier.height(12.dp))
                    MusicPill(stringResource(holiday.music), look.ink, onPlayMusic)
                }
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd)) {
            Icon(Icons.Rounded.Close, stringResource(UiR.string.action_close), tint = Color.White.copy(alpha = SOFT_TEXT))
        }
    }
}

/** Vidrio blanco con letra oscura: se lee igual en todos los temas. */
@Composable
private fun MusicPill(text: String, ink: Color, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    val tint = if (LocalBackdrop.current == null) Color.Transparent else Color.Unspecified
    Row(
        Modifier
            .interactionStates(interaction, CircleShape)
            .liquidGlass(CircleShape, GlassWeight.Control, tint, Color.White.copy(alpha = PILL_FILL), press)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .heightIn(min = Dimens.MinTouchTarget)
            .padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = ink)
    }
}

/** El fondo de la tarjeta y la letra de su botón: pino en Navidad, la medianoche en año nuevo. */
private class HolidayLook(val top: Color, val bottom: Color, val ink: Color = top)

private val PINE = HolidayLook(top = Color(0xFF14503C), bottom = Color(0xFF0A2230))
private val MIDNIGHT = HolidayLook(top = Color(0xFF2A2C7A), bottom = Color(0xFF0C0F2B))

private val Holiday.look: HolidayLook
    get() = when (this) {
        Holiday.CHRISTMAS -> PINE
        Holiday.NEW_YEAR -> MIDNIGHT
    }

/** El oro de los dos dibujos. */
internal object HolidayColors {
    val Gold = Color(0xFFE8C170)
    val GoldLight = Color(0xFFFFE9BD)
}

private val MAX_WIDTH = 560.dp
private val GLOW = 130.dp
private val GLOW_X = 54.dp
private val GLOW_Y = 70.dp
private const val GLOW_ALPHA = 0.26f

/** Otro fuego artificial, lejos, en la esquina de abajo. */
private val FAR = 22.dp
private val FAR_X = 40.dp
private val FAR_Y = 38.dp
private const val FAR_ALPHA = 0.4f
private const val SOFT_TEXT = 0.88f
private const val PILL_FILL = 0.88f
