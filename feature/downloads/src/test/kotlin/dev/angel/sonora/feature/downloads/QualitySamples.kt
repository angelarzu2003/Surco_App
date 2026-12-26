package dev.angel.sonora.feature.downloads

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.streaming.ImprovableSong
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.testing.testTrack

internal const val MB = 1024L * 1024L

internal val HI_RES = option("audio/flac", sizeMb = 90, bits = 24, hz = 96_000)
internal val FLAC = option("audio/flac", sizeMb = 30, bits = 16)
internal val OPUS = option("audio/webm; codecs=\"opus\"", sizeMb = 4, kbps = 160, hz = 48_000)

/** Un MP3 de 128 kbps con estas versiones mejores, de la mejor a la peor. */
internal fun song(id: Long, vararg options: QualityOption) = ImprovableSong(
    testTrack(id, mimeType = "audio/mpeg", bitDepth = null, bitrateKbps = 128),
    options.toList(),
)

private fun option(mime: String, sizeMb: Int, kbps: Int? = null, bits: Int? = null, hz: Int = 44_100) = QualityOption(
    remote = null,
    title = "Canción",
    artist = "Artista",
    candidate = StreamCandidate(ProviderId.JAMENDO, "", mime, bitrateKbps = kbps, sampleRateHz = hz, bitDepth = bits),
    sizeBytes = sizeMb * MB,
    sizeEstimated = false,
)
