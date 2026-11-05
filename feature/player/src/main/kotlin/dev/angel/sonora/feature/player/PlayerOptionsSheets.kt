package dev.angel.sonora.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.SleepTimer
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.glass.GlassChip
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.player.R
import java.text.DateFormat
import java.text.DecimalFormat
import java.util.Date
import kotlin.time.Duration.Companion.minutes

/** Velocidad 0.5×–2× (plan v1). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SpeedSheet(current: Float, onSelect: (Float) -> Unit, onDismiss: () -> Unit) {
    SonoraSheet(onDismissRequest = onDismiss) {
        SheetContent(stringResource(R.string.player_speed)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SleepTimer.SPEEDS.forEach { speed ->
                    GlassChip(selected = speed == current, onClick = { onSelect(speed) }, label = speedLabel(speed))
                }
            }
            Text(
                stringResource(R.string.speed_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Temporizador de apagado: minutos fijos o al terminar la canción (plan v1). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SleepTimerSheet(current: SleepTimer?, now: () -> Long, onSelect: (SleepTimer?) -> Unit, onDismiss: () -> Unit) {
    SonoraSheet(onDismissRequest = onDismiss) {
        SheetContent(stringResource(R.string.player_sleep_timer)) {
            current?.let { Text(sleepStatus(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SleepTimer.MINUTES.forEach { minutes ->
                    GlassChip(
                        selected = false,
                        onClick = { onSelect(SleepTimer.At(now() + minutes.minutes.inWholeMilliseconds)) },
                        label = stringResource(R.string.sleep_minutes, minutes),
                    )
                }
                GlassChip(
                    selected = current == SleepTimer.EndOfTrack,
                    onClick = { onSelect(SleepTimer.EndOfTrack) },
                    label = stringResource(R.string.sleep_end_of_track),
                )
            }
            if (current != null) {
                TextButton(onClick = { onSelect(null) }) { Text(stringResource(R.string.sleep_off)) }
            }
        }
    }
}

@Composable
private fun SheetContent(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Dimens.ScreenPadding).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        content()
    }
}

@Composable
internal fun speedLabel(speed: Float): String = stringResource(R.string.speed_value, DecimalFormat("0.##").format(speed))

@Composable
internal fun sleepStatus(timer: SleepTimer): String = when (timer) {
    is SleepTimer.At -> stringResource(
        R.string.sleep_active_until,
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(timer.endsAtMs)),
    )

    SleepTimer.EndOfTrack -> stringResource(R.string.sleep_active_track)
}
