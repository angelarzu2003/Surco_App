package dev.angel.sonora.core.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.angel.sonora.core.domain.model.AudioCodec
import dev.angel.sonora.core.domain.model.BluetoothCodec
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.StreamFormat
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R

@Composable
fun qualityLevelLabel(level: QualityLevel): String? = when (level) {
    QualityLevel.HI_RES -> stringResource(R.string.quality_hi_res)
    QualityLevel.LOSSLESS -> stringResource(R.string.quality_lossless)
    QualityLevel.HIGH -> stringResource(R.string.quality_high)
    QualityLevel.STANDARD -> stringResource(R.string.quality_standard)
    QualityLevel.LOW -> stringResource(R.string.quality_low)
    QualityLevel.UNKNOWN -> null
}

/**
 * Texto de calidad bajo el artista, p. ej. "FLAC · 24-bit / 96 kHz · Hi-Res".
 * Usa primero los datos del archivo y completa con lo que reporta el reproductor.
 */
@Composable
fun qualityDescription(track: Track?, format: StreamFormat?): String? {
    val codec = track?.codec?.takeIf { it != AudioCodec.OTHER } ?: AudioCodec.fromMimeType(format?.mimeType)
    val sampleRate = track?.sampleRateHz ?: format?.sampleRateHz
    val bitrate = track?.bitrateKbps ?: format?.bitrateKbps
    val level = QualityClassifier.classify(codec, track?.bitDepth, sampleRate, bitrate)
    return joinSubtitle(
        codec.displayName,
        if (codec.isLossless) resolutionText(track?.bitDepth, sampleRate) else bitrate?.let { stringResource(R.string.quality_kbps, it) },
        qualityLevelLabel(level),
    ).ifEmpty { null }
}

/** "24-bit / 96 kHz", o lo que se sepa; null si no se sabe nada. */
@Composable
fun resolutionText(bits: Int?, sampleRateHz: Int?): String? = when {
    sampleRateHz == null -> bits?.let { stringResource(R.string.quality_bits, it) }
    bits == null -> stringResource(R.string.quality_rate, formatKhz(sampleRateHz))
    else -> stringResource(R.string.quality_bits_rate, bits, formatKhz(sampleRateHz))
}

/** "LDAC · 24-bit / 96 kHz · 990 kbps" (lo que se sepa). */
@Composable
fun bluetoothCodecText(codec: BluetoothCodec): String = joinSubtitle(
    codec.kind.displayName,
    resolutionText(codec.bitsPerSample, codec.sampleRateHz),
    codec.fixedKbps?.let { stringResource(R.string.quality_kbps, it) }
        ?: codec.kind.maxKbps?.let { stringResource(R.string.quality_up_to_kbps, it) },
)
