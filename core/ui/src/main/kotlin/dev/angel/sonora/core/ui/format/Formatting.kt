package dev.angel.sonora.core.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.angel.sonora.core.domain.model.AppError
import dev.angel.sonora.core.domain.model.AudioCodec
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.StreamFormat
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import java.text.DecimalFormat

private const val SEPARATOR = " · "
private const val MS_PER_SECOND = 1000
private const val SECONDS_PER_MINUTE = 60
private const val SECONDS_PER_HOUR = 3600
private const val HZ_PER_KHZ = 1000.0

/** La duración de una canción para su subtítulo; sin duración conocida (0) no se pone nada en vez de "0:00". */
fun songDuration(ms: Long): String? = if (ms > 0) formatDuration(ms) else null

/** 225000 → "3:45"; 3725000 → "1:02:05". */
fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / MS_PER_SECOND).coerceAtLeast(0)
    val hours = totalSeconds / SECONDS_PER_HOUR
    val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/** 44100 → "44.1"; 96000 → "96". */
fun formatKhz(hz: Int): String = DecimalFormat("0.#").format(hz / HZ_PER_KHZ)

@Composable
fun artistOrUnknown(artist: String): String = artist.ifEmpty { stringResource(R.string.unknown_artist) }

@Composable
fun albumOrUnknown(album: String): String = album.ifEmpty { stringResource(R.string.unknown_album) }

@Composable
fun songCount(count: Int): String = pluralStringResource(R.plurals.count_songs, count, count)

/** "12 canciones", o "☁ En línea · 12 canciones" si se guardó desde internet (álbum o lista enlazada). */
@Composable
fun playlistSubtitle(playlist: Playlist): String = if (playlist.sourceUrl !=
    null
) {
    stringResource(R.string.playlist_online, songCount(playlist.trackCount))
} else {
    songCount(playlist.trackCount)
}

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
    val bitDepth = track?.bitDepth
    val bitrate = track?.bitrateKbps ?: format?.bitrateKbps
    val level = QualityClassifier.classify(codec, bitDepth, sampleRate, bitrate)

    val parts = buildList {
        if (codec.displayName.isNotEmpty()) add(codec.displayName)
        when {
            codec.isLossless && bitDepth != null && sampleRate != null ->
                add(stringResource(R.string.quality_bits_rate, bitDepth, formatKhz(sampleRate)))

            codec.isLossless && sampleRate != null ->
                add(stringResource(R.string.quality_rate, formatKhz(sampleRate)))

            !codec.isLossless && bitrate != null ->
                add(stringResource(R.string.quality_kbps, bitrate))
        }
        qualityLevelLabel(level)?.let(::add)
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(SEPARATOR)
}

@Composable
fun errorMessage(error: AppError): String = when (error) {
    AppError.FileNotFound -> stringResource(R.string.player_error_file)
    AppError.UnsupportedFormat -> stringResource(R.string.player_error_format)
    AppError.PermissionDenied -> stringResource(R.string.player_error_permission)
    is AppError.Playback, is AppError.Unexpected -> stringResource(R.string.player_error_generic)
}

fun joinSubtitle(vararg parts: String?): String = parts.filterNot { it.isNullOrBlank() }.joinToString(SEPARATOR)
