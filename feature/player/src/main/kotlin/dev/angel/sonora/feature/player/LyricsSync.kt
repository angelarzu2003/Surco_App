package dev.angel.sonora.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import java.text.DecimalFormat
import kotlin.math.absoluteValue

/** El ajuste de la letra y cómo cambiarlo. */
internal class LyricsSync(val offsetMs: Long = 0L, val onShift: (Long) -> Unit = {}, val onReset: () -> Unit = {})

/** Dónde va la canción para la letra: con [offsetMs] a favor, cada línea sale antes. */
@Composable
internal fun rememberShifted(position: LongState, offsetMs: Long): LongState = remember(position, offsetMs) {
    if (offsetMs == 0L) position else ShiftedPosition(position, offsetMs)
}

private class ShiftedPosition(private val position: LongState, private val offsetMs: Long) : LongState {
    override val longValue: Long get() = position.longValue + offsetMs
}

/**
 * Al pie de la letra: de dónde salió y, si va por tiempos, "¿No va a tiempo?". Al tocarlo salen los botones para adelantarla
 * o atrasarla; se ve al momento en la propia letra, así que no hace falta confirmar nada.
 */
@Composable
internal fun LyricsFooter(credit: String, sync: LyricsSync?) {
    var adjusting by rememberSaveable { mutableStateOf(false) }
    if (sync != null && adjusting) {
        SyncControls(sync, onDone = { adjusting = false })
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            credit,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        if (sync != null) TextButton(onClick = { adjusting = true }) { Text(stringResource(R.string.lyrics_sync_open)) }
    }
}

@Composable
private fun SyncControls(sync: LyricsSync, onDone: () -> Unit) {
    GlassCard(Modifier.padding(vertical = 4.dp), inset = 0.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LiquidIconButton(
                Icons.Rounded.Remove,
                stringResource(R.string.lyrics_sync_later),
                onClick = { sync.onShift(-LyricsOffsetViewModel.STEP_MS) },
            )
            // Con el ajuste puesto, tocar el texto lo quita.
            TextButton(onClick = sync.onReset, enabled = sync.offsetMs != 0L, modifier = Modifier.weight(1f)) {
                Text(
                    offsetText(sync.offsetMs),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            LiquidIconButton(
                Icons.Rounded.Add,
                stringResource(R.string.lyrics_sync_sooner),
                onClick = { sync.onShift(LyricsOffsetViewModel.STEP_MS) },
            )
            LiquidIconButton(Icons.Rounded.Check, stringResource(R.string.lyrics_sync_done), onClick = onDone)
        }
    }
}

@Composable
private fun offsetText(offsetMs: Long): String {
    val seconds = DecimalFormat("0.#").format(offsetMs.absoluteValue / MS_PER_SECOND)
    return when {
        offsetMs > 0 -> stringResource(R.string.lyrics_sync_ahead, seconds)
        offsetMs < 0 -> stringResource(R.string.lyrics_sync_behind, seconds)
        else -> stringResource(R.string.lyrics_sync_none)
    }
}

private const val MS_PER_SECOND = 1000.0
