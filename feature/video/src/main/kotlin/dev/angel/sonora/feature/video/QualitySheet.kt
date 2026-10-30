package dev.angel.sonora.feature.video

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.VideoStream
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.theme.Dimens

/** Calidades del video: "Automática" (según la conexión) y cada resolución que el teléfono puede reproducir. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QualitySheet(state: VideoUiState, onChoose: (VideoStream?) -> Unit, onDismiss: () -> Unit) {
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
                    detail = joinSubtitle(codecName(stream.codec), stream.bitrateKbps?.let { mbPerMinute(it) }),
                    selected = !state.auto && stream == state.quality,
                    onClick = { onChoose(stream) },
                )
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

private fun codecName(codec: String): String = when {
    codec.startsWith("avc") -> "H.264"
    codec.startsWith("vp9") || codec.startsWith("vp09") -> "VP9"
    codec.startsWith("av01") -> "AV1"
    else -> codec
}

/** Cuánto gasta de datos: "≈ 18 MB/min". */
@Composable
private fun mbPerMinute(kbps: Int): String =
    stringResource(R.string.videos_mb_per_minute, (kbps * SECONDS_PER_MINUTE / BITS_PER_BYTE / KB_PER_MB).coerceAtLeast(1))

private const val SECONDS_PER_MINUTE = 60
private const val BITS_PER_BYTE = 8
private const val KB_PER_MB = 1000
