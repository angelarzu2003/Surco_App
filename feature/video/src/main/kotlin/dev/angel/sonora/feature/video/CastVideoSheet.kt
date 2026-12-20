package dev.angel.sonora.feature.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.playback.CastDevice
import dev.angel.sonora.core.domain.playback.CastError
import dev.angel.sonora.core.domain.playback.CastStatus
import dev.angel.sonora.core.domain.playback.VideoCastStatus
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.component.rememberLocalNetworkAccess
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.video.R

/**
 * "Transmitir": los aparatos de la red (Xbox, TV) y, ya transmitiendo, los controles del video en el aparato. El video
 * se manda en hasta 1080p (imagen y sonido juntos en el teléfono).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CastVideoSheet(
    devices: CastStatus,
    casting: VideoCastStatus?,
    onSearch: () -> Unit,
    onCast: (CastDevice) -> Unit,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Android 17+ pide el permiso de red local antes de poder ver la Xbox o la TV.
    val search = rememberLocalNetworkAccess(onSearch)
    LaunchedEffect(Unit) { if (casting == null && devices.error == CastError.NO_PERMISSION) search() }
    SonoraSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.videos_cast_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
            )
            if (casting != null) {
                Controls(casting, onToggle, onSeek, onStop)
            } else {
                Devices(devices, search, onCast)
            }
        }
    }
}

@Composable
private fun Controls(casting: VideoCastStatus, onToggle: () -> Unit, onSeek: (Long) -> Unit, onStop: () -> Unit) {
    Column(Modifier.padding(horizontal = Dimens.ScreenPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.videos_cast_on, casting.device.name), style = MaterialTheme.typography.titleMedium)
        Text(casting.video.title, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val status = when {
            casting.failed -> stringResource(R.string.videos_cast_failed)
            casting.playing -> stringResource(R.string.videos_cast_playing, "${casting.video.height}p")
            else -> stringResource(R.string.videos_cast_paused)
        }
        Text(status, color = if (casting.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        val duration = casting.video.durationMs
        if (duration > 0) {
            LinearProgressIndicator(
                progress = { (casting.positionMs.toFloat() / duration).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text("${formatDuration(casting.positionMs)} / ${formatDuration(duration)}", style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onSeek(casting.positionMs - STEP_MS) }) {
                Icon(Icons.Rounded.Replay10, stringResource(R.string.videos_cast_back))
            }
            FilledIconButton(onClick = onToggle, modifier = Modifier.size(56.dp)) {
                Icon(
                    if (casting.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    stringResource(if (casting.playing) R.string.videos_cast_pause else R.string.videos_cast_play),
                )
            }
            IconButton(onClick = { onSeek(casting.positionMs + STEP_MS) }) {
                Icon(Icons.Rounded.Forward10, stringResource(R.string.videos_cast_forward))
            }
        }
        OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.videos_cast_stop)) }
    }
}

@Composable
private fun Devices(devices: CastStatus, onSearch: () -> Unit, onCast: (CastDevice) -> Unit) {
    Text(
        stringResource(R.string.videos_cast_intro),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
    )
    if (devices.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(Dimens.ScreenPadding))
    val problem = when (devices.error) {
        CastError.NO_WIFI -> R.string.videos_cast_no_wifi
        CastError.NOTHING_FOUND -> R.string.videos_cast_nothing
        CastError.DEVICE_FAILED -> R.string.videos_cast_failed
        CastError.NO_PERMISSION -> R.string.videos_cast_permission
        else -> null
    }
    problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(Dimens.ScreenPadding)) }
    devices.devices.forEach { device ->
        ListItem(
            headlineContent = { Text(device.name) },
            supportingContent = device.model?.let { model -> { Text(model) } },
            leadingContent = { Icon(Icons.Rounded.Tv, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { onCast(device) },
        )
    }
    if (!devices.searching) {
        TextButton(onClick = onSearch, modifier = Modifier.padding(horizontal = Dimens.ScreenPadding)) {
            val label = if (devices.error == CastError.NO_PERMISSION) R.string.videos_cast_allow else R.string.videos_cast_search_again
            Text(stringResource(label))
        }
    }
}

private const val STEP_MS = 10_000L
