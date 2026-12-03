package dev.angel.sonora.feature.tidal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.tidal.R as TidalR
import kotlinx.coroutines.delay

/** Lo que suena, con la calidad que de verdad está llegando. */
@Composable
internal fun TidalBar(track: TidalTrack, viewModel: TidalViewModel, modifier: Modifier = Modifier) {
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    var position by remember(track.id) { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(track.id, playback.playing) {
        while (playback.playing) {
            position = viewModel.positionMs()
            delay(TICK_MS)
        }
    }
    Column(modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing)) {
            Artwork(track.artworkUrl, contentDescription = null, modifier = Modifier.size(Dimens.RowArtwork))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val problem = playback.problem
                Text(
                    if (problem != null) stringResource(problemText(problem)) else qualityText(playback.quality),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (playback.loading) {
                CircularProgressIndicator(Modifier.size(36.dp))
            } else {
                FilledIconButton(onClick = viewModel::toggle) {
                    if (playback.playing) {
                        Icon(Icons.Rounded.Pause, stringResource(TidalR.string.tidal_pause))
                    } else {
                        Icon(Icons.Rounded.PlayArrow, stringResource(TidalR.string.tidal_play))
                    }
                }
            }
        }
        val total = track.durationMs.coerceAtLeast(1L).toFloat()
        Slider(
            value = dragging ?: (position / total).coerceIn(0f, 1f),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let {
                    position = (it * total).toLong()
                    viewModel.seek(position)
                }
                dragging = null
            },
        )
    }
}

@Composable
private fun qualityText(quality: TidalQuality?): String {
    if (quality == null) return ""
    val label = qualityLabel(quality)
    return if (quality.preview) {
        listOf(stringResource(TidalR.string.tidal_preview), label).filter {
            it.isNotEmpty()
        }.joinToString(" · ")
    } else {
        label
    }
}

/** "FLAC · 24-bit · 96 kHz": solo los datos que TIDAL dio. */
internal fun qualityLabel(quality: TidalQuality): String = listOfNotNull(
    if (quality.isLossless) "FLAC" else quality.codec?.uppercase(),
    quality.bitDepth?.takeIf { it > 0 }?.let { "$it-bit" },
    quality.sampleRate?.takeIf { it > 0 }?.let { "${trimmed(it / HZ_PER_KHZ)} kHz" },
).joinToString(" · ")

private fun trimmed(value: Float): String = if (value % 1f == 0f) value.toInt().toString() else value.toString()

private fun problemText(problem: TidalProblem): Int = when (problem) {
    TidalProblem.SUBSCRIPTION -> TidalR.string.tidal_problem_subscription
    TidalProblem.REGION -> TidalR.string.tidal_problem_region
    TidalProblem.NETWORK -> TidalR.string.tidal_problem_network
    TidalProblem.OTHER_DEVICE -> TidalR.string.tidal_problem_device
    TidalProblem.OTHER -> TidalR.string.tidal_problem_other
}

private const val TICK_MS = 500L
private const val HZ_PER_KHZ = 1000f
