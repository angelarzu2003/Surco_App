package dev.angel.sonora.feature.video

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.AudioKind
import dev.angel.sonora.core.domain.model.VideoAudio
import dev.angel.sonora.core.domain.model.VideoStream
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.video.R

/** Calidades del video: "Automática" (según la conexión) y cada resolución que el teléfono puede reproducir. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QualitySheet(
    state: VideoUiState,
    onChoose: (VideoStream?) -> Unit,
    onChooseAudio: (VideoAudio) -> Unit,
    onBackgroundAudio: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    SonoraSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.videos_quality),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
            )
            QualityRow(
                title = stringResource(R.string.videos_quality_auto),
                detail = stringResource(R.string.videos_quality_auto_desc),
                selected = state.auto,
                onClick = { onChoose(null) },
            )
            state.qualities.forEach { stream ->
                QualityRow(
                    title = stream.label,
                    detail = joinSubtitle(codecName(stream.codec), dataPerMinute(stream, state.details?.durationMs ?: 0)),
                    selected = !state.auto && stream == state.quality,
                    onClick = { onChoose(stream) },
                )
            }
            // Seguir oyendo el video con la pantalla apagada o usando otra app (como un podcast).
            ListItem(
                headlineContent = { Text(stringResource(R.string.videos_background_audio)) },
                supportingContent = { Text(stringResource(R.string.videos_background_audio_desc)) },
                trailingContent = { Switch(checked = state.backgroundAudio, onCheckedChange = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.toggleable(value = state.backgroundAudio, role = Role.Switch, onValueChange = onBackgroundAudio),
            )
            // Doblajes: solo si el video trae más de una pista. La original queda elegida por defecto.
            val tracks = state.details?.audioTracks.orEmpty()
            if (tracks.size > 1) {
                Text(
                    stringResource(R.string.videos_audio),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = Dimens.ScreenPadding, end = Dimens.ScreenPadding, top = 16.dp, bottom = 4.dp),
                )
                tracks.forEach { track ->
                    QualityRow(
                        title = track.language ?: stringResource(R.string.videos_audio_unknown),
                        detail = audioKindLabel(track.kind),
                        selected = track.trackId == state.audio?.trackId,
                        onClick = { onChooseAudio(track) },
                    )
                }
            }
        }
    }
}

@Composable
private fun QualityRow(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    )
}

/** Lo que dice el botón: "Auto · 720p" o "1080p". */
@Composable
internal fun qualityLabel(state: VideoUiState): String? {
    val label = state.quality?.label ?: return null
    return if (state.auto) stringResource(R.string.videos_quality_auto_short, label) else label
}

@Composable
private fun audioKindLabel(kind: AudioKind): String = stringResource(
    when (kind) {
        AudioKind.ORIGINAL -> R.string.videos_audio_original
        AudioKind.DUBBED -> R.string.videos_audio_dubbed
        AudioKind.DESCRIPTIVE -> R.string.videos_audio_descriptive
        AudioKind.OTHER -> R.string.videos_audio_other
    },
)

internal fun codecName(codec: String): String = when {
    codec.startsWith("avc") -> "H.264"
    codec.startsWith("vp9") || codec.startsWith("vp09") -> "VP9"
    codec.startsWith("av01") -> "AV1"
    else -> codec
}

/**
 * Cuánto gasta de datos: "≈ 18 MB/min" con el tamaño exacto que da YouTube. Sin él, "hasta 50 MB/min": el bitrate
 * de YouTube suele ser el pico, 3 o 4 veces lo que de verdad se baja (medido el 10/12).
 */
@Composable
private fun dataPerMinute(stream: VideoStream, durationMs: Long): String? {
    val minutes = durationMs / MS_PER_MINUTE.toDouble()
    val exact = stream.sizeBytes?.takeIf { minutes > 0 }?.let { (it / BYTES_PER_MB / minutes).toInt().coerceAtLeast(1) }
    if (exact != null) return stringResource(R.string.videos_mb_per_minute, exact)
    val kbps = stream.bitrateKbps ?: return null
    return stringResource(R.string.videos_mb_per_minute_max, (kbps * SECONDS_PER_MINUTE / BITS_PER_BYTE / KB_PER_MB).coerceAtLeast(1))
}

private const val SECONDS_PER_MINUTE = 60
private const val BITS_PER_BYTE = 8
private const val KB_PER_MB = 1000
private const val BYTES_PER_MB = 1_000_000.0
private const val MS_PER_MINUTE = 60_000L
