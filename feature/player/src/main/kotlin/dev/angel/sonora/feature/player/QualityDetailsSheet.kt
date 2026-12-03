package dev.angel.sonora.feature.player

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.AudioCodec
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.Authenticity
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.ResolvedStream
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.format.formatKhz
import dev.angel.sonora.core.ui.format.formatMegabytes
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.qualityLevelLabel
import dev.angel.sonora.core.ui.format.sourceLabel
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.player.R as PlayerR

/** El detalle de lo que suena, abierto desde los ⋮ de la canción. */
@Composable
fun PlayingQualitySheet(viewModel: PlayerViewModel, onFindBetter: (Track) -> Unit, onDismiss: () -> Unit) {
    val track by viewModel.displayTrack.collectAsStateWithLifecycle()
    val authenticity by viewModel.authenticity.collectAsStateWithLifecycle()
    val stream by viewModel.stream.collectAsStateWithLifecycle()
    val route by viewModel.route.collectAsStateWithLifecycle()
    track?.let {
        QualityDetailsSheet(it, authenticity, stream, route, viewModel::refreshRoute, onFindBetter, onDismiss)
    }
}

/**
 * Detalle de la calidad real (plan, "Al tocar la etiqueta"): formato, resolución, tamaño, de dónde viene y por
 * dónde sale. Con Bluetooth explica cómo activar LDAC/LHDC; si el archivo es con pérdida ofrece buscar otro.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QualityDetailsSheet(
    track: Track,
    authenticity: AuthenticityCheck?,
    stream: ResolvedStream?,
    route: AudioRoute,
    onRefreshRoute: () -> Unit,
    onFindBetter: (Track) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) { onRefreshRoute() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onRefreshRoute() }
    val codec = track.codec
    val level = track.quality

    SonoraSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = Dimens.ScreenPadding).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(PlayerR.string.quality_sheet_title), style = MaterialTheme.typography.titleLarge)
            DetailRow(
                stringResource(PlayerR.string.quality_format),
                joinSubtitle(
                    codec.displayName.ifEmpty {
                        track.mimeType
                    },
                    qualityLevelLabel(level),
                ),
            )
            DetailRow(stringResource(PlayerR.string.quality_resolution), resolution(track))
            track.sizeBytes?.takeIf {
                it > 0
            }?.let { DetailRow(stringResource(PlayerR.string.quality_size), stringResource(R.string.download_size, formatMegabytes(it))) }
            if (authenticity != null) {
                DetailRow(stringResource(PlayerR.string.quality_authenticity), authenticityText(authenticity.result, authenticity.cutoffHz))
                Note(stringResource(PlayerR.string.authenticity_note))
            }
            DetailRow(stringResource(PlayerR.string.quality_source), source(track, stream))
            DetailRow(stringResource(PlayerR.string.quality_output), output(route))
            route.headphones?.inUse?.let { codec ->
                val best = route.headphones?.best?.takeIf { it.kind != codec.kind }
                val value = if (best != null) {
                    stringResource(PlayerR.string.quality_bt_codec_below, codec.kind.displayName, best.kind.displayName)
                } else {
                    codec.kind.displayName
                }
                DetailRow(stringResource(PlayerR.string.quality_bt_codec), value)
            }
            HorizontalDivider()

            if (route.output == AudioOutput.BLUETOOTH) {
                when {
                    route.supportedCodecs.isNotEmpty() ->
                        Note(stringResource(PlayerR.string.quality_codecs_supported, route.supportedCodecs.joinToString()))

                    route.codecsNeedPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                        TextButton(onClick = { permission.launch(Manifest.permission.BLUETOOTH_CONNECT) }) {
                            Text(stringResource(PlayerR.string.quality_codecs_permission))
                        }
                }
                Note(stringResource(PlayerR.string.quality_codec_help))
            }
            // Un MP3/AAC/Opus por LDAC sigue sonando como el archivo: el codec no recupera lo que se perdió.
            if (!codec.isLossless && codec != AudioCodec.OTHER && route.output != AudioOutput.SPEAKER) {
                Note(stringResource(PlayerR.string.quality_lossy_warning, codec.displayName))
            }
            if (!codec.isLossless && level != QualityLevel.HIGH) {
                LiquidButton(onClick = {
                    onDismiss()
                    onFindBetter(track)
                }) {
                    Icon(Icons.Rounded.Search, contentDescription = null)
                    Text(stringResource(PlayerR.string.action_find_better), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(2f))
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun resolution(track: Track): String? {
    val rate = track.sampleRateHz
    val bits = track.bitDepth
    return when {
        track.codec.isLossless && bits != null && rate != null -> stringResource(R.string.quality_bits_rate, bits, formatKhz(rate))

        rate != null && track.bitrateKbps != null -> joinSubtitle(
            stringResource(R.string.quality_kbps, track.bitrateKbps!!),
            stringResource(R.string.quality_rate, formatKhz(rate)),
        )

        track.bitrateKbps != null -> stringResource(R.string.quality_kbps, track.bitrateKbps!!)

        rate != null -> stringResource(R.string.quality_rate, formatKhz(rate))

        else -> null
    }
}

/** Solo de dónde suena para quien escucha: el teléfono, una descarga o internet (sin catálogo ni plan). */
@Composable
private fun source(track: Track, stream: ResolvedStream?): String = when {
    !track.isRemote -> sourceLabel(track.source)
    stream?.isOffline == true -> stringResource(PlayerR.string.quality_from_download)
    else -> stringResource(PlayerR.string.quality_online)
}

@Composable
private fun output(route: AudioRoute): String {
    val kind = stringResource(
        when (route.output) {
            AudioOutput.SPEAKER -> PlayerR.string.output_speaker
            AudioOutput.WIRED -> PlayerR.string.output_wired
            AudioOutput.USB -> PlayerR.string.output_usb
            AudioOutput.BLUETOOTH -> PlayerR.string.output_bluetooth
            AudioOutput.UNKNOWN -> PlayerR.string.output_unknown
        },
    )
    val device = route.deviceName?.takeIf { route.output != AudioOutput.SPEAKER }
    return joinSubtitle(kind, device, if (route.bitPerfect) stringResource(PlayerR.string.quality_bit_perfect) else null)
}

@Composable
private fun authenticityText(authenticity: Authenticity, cutoffHz: Float): String {
    val khz = formatKhz(cutoffHz.toInt())
    return when (authenticity) {
        Authenticity.GENUINE -> stringResource(PlayerR.string.authenticity_genuine, khz)
        Authenticity.FROM_LOW_BITRATE_MP3 -> stringResource(PlayerR.string.authenticity_mp3_low, khz)
        Authenticity.FROM_HIGH_BITRATE_LOSSY -> stringResource(PlayerR.string.authenticity_mp3_high, khz)
        Authenticity.UPSAMPLED -> stringResource(PlayerR.string.authenticity_upsampled, khz)
    }
}
