package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.LiquidButton

/** Una nota corta con su ícono y, si se puede hacer algo, su botón. [good]: todo va bien (en verde). */
@Composable
fun NoteCard(icon: ImageVector, text: String, modifier: Modifier = Modifier, good: Boolean = false, action: NoteAction? = null) {
    val ink = MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(NOTE_CORNER)
    Column(
        modifier
            .fillMaxWidth()
            .background(ink.copy(alpha = FILL), shape)
            .border(0.5.dp, ink.copy(alpha = BORDER), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (good) goodColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
        if (action != null) {
            LiquidButton(onClick = action.onClick, enabled = action.enabled, modifier = Modifier.align(Alignment.End)) {
                Text(action.label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** El botón de una nota. */
class NoteAction(val label: String, val onClick: () -> Unit, val enabled: Boolean = true)

@Composable
private fun goodColor(): Color = if (GlassDefaults.isDark()) GOOD_ON_DARK else GOOD_ON_LIGHT

private val NOTE_CORNER = 18.dp
private const val FILL = 0.06f
private const val BORDER = 0.12f
private val GOOD_ON_DARK = Color(0xFF8FE3B0)
private val GOOD_ON_LIGHT = Color(0xFF1E8A4C)
