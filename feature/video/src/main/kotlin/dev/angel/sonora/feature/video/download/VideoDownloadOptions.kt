package dev.angel.sonora.feature.video.download

import dev.angel.sonora.core.domain.model.AudioKind
import dev.angel.sonora.core.domain.model.VideoAudio
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoStream

/** Una calidad para descargar: la imagen y el sonido que se unen, el formato del archivo y su tamaño aproximado. */
data class DownloadOption(val video: VideoStream, val audio: VideoAudio, val webm: Boolean, val sizeMb: Long?)

/**
 * Qué se puede descargar. Android une imagen y sonido sin recodificar solo en combinaciones fijas: H.264 + AAC en MP4
 * (lo que abre cualquier reproductor; hasta 1080p) o VP9 + Opus en WebM (1440p y 4K). AV1 se deja fuera: Android
 * no lo puede meter en un MP4 hasta la versión 14. El sonido es la pista que se está escuchando (original o doblaje).
 */
object VideoDownloadOptions {

    fun options(details: VideoDetails, listening: VideoAudio?): List<DownloadOption> {
        val trackId = listening?.trackId ?: details.audio?.trackId
        val aac = best(details.allAudio, trackId) { it.mimeType?.contains("mp4") == true }
        val opus = best(details.allAudio, trackId) { it.mimeType?.contains("webm") == true }
        val seconds = details.durationMs / MS_PER_SECOND
        return details.streams
            .groupBy { it.label }
            .values
            .mapNotNull { same ->
                val mp4 = same.firstOrNull { it.codec.startsWith("avc") }
                val webm = same.firstOrNull { it.codec.startsWith("vp9") || it.codec.startsWith("vp09") }
                when {
                    mp4 != null && aac != null -> DownloadOption(mp4, aac, webm = false, size(mp4, aac, seconds))
                    webm != null && opus != null -> DownloadOption(webm, opus, webm = true, size(webm, opus, seconds))
                    else -> null
                }
            }
            .sortedWith(compareByDescending<DownloadOption> { it.video.height }.thenByDescending { it.video.fps })
    }

    /** La de esa pista; si no la hay en ese formato, la original; si tampoco, la mejor que haya. */
    private fun best(all: List<VideoAudio>, trackId: String?, format: (VideoAudio) -> Boolean): VideoAudio? {
        val candidates = all.filter(format)
        return candidates.filter { it.trackId == trackId }.maxByOrNull { it.bitrateKbps ?: 0 }
            ?: candidates.filter { it.kind == AudioKind.ORIGINAL }.maxByOrNull { it.bitrateKbps ?: 0 }
            ?: candidates.maxByOrNull { it.bitrateKbps ?: 0 }
    }

    private fun size(video: VideoStream, audio: VideoAudio, seconds: Long): Long? {
        val kbps = (video.bitrateKbps ?: return null) + (audio.bitrateKbps ?: 0)
        return (kbps * seconds / BITS_PER_BYTE / KB_PER_MB).takeIf { seconds > 0 }?.coerceAtLeast(1)
    }

    private const val MS_PER_SECOND = 1000L
    private const val BITS_PER_BYTE = 8
    private const val KB_PER_MB = 1000
}
