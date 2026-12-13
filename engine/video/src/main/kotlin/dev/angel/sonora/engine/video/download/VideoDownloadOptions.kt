package dev.angel.sonora.engine.video.download

import dev.angel.sonora.core.domain.model.AudioKind
import dev.angel.sonora.core.domain.model.VideoAudio
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoStream

/**
 * Una calidad para descargar: la imagen y el sonido que se unen y el formato del archivo. [sizeBytes] es lo que pesa:
 * exacto si YouTube dio el tamaño de los dos archivos ([exactSize]); si no, calculado con el pico, que es lo más que
 * puede pesar (se muestra "hasta").
 */
data class DownloadOption(val video: VideoStream, val audio: VideoAudio, val webm: Boolean, val sizeBytes: Long?, val exactSize: Boolean)

/**
 * Qué se puede descargar. Android une imagen y sonido sin recodificar solo en combinaciones fijas: VP9 + Opus en WebM,
 * H.264 + AAC en MP4 y, desde Android 14, AV1 + AAC en MP4. De cada calidad se ofrece la más liviana que el teléfono
 * pueda unir y reproducir (medido el 10/12 con videos de 30 a 60 min: VP9 pesa 30–45 % menos que H.264 en 1080p y
 * AV1, 10–26 % menos que VP9 en 1440p y 4K). El sonido es la pista que se está escuchando (original o doblaje).
 */
object VideoDownloadOptions {

    /** [av1]: si el teléfono puede meter AV1 en un MP4 y reproducirlo ([VideoCodecSupport.av1Downloads]). */
    fun options(details: VideoDetails, listening: VideoAudio?, av1: Boolean = false): List<DownloadOption> {
        val trackId = listening?.trackId ?: details.audio?.trackId
        val aac = best(details.allAudio, trackId) { it.mimeType?.contains("mp4") == true }
        val opus = best(details.allAudio, trackId) { it.mimeType?.contains("webm") == true }
        val seconds = details.durationMs / MS_PER_SECOND
        return details.streams
            .groupBy { it.label }
            .values
            .mapNotNull { same ->
                val av1Stream = same.firstOrNull { it.codec.startsWith("av01") }?.takeIf { av1 }
                val vp9 = same.firstOrNull { it.codec.startsWith("vp9") || it.codec.startsWith("vp09") }
                val h264 = same.firstOrNull { it.codec.startsWith("avc") }
                val candidates = listOfNotNull(
                    av1Stream?.let { v -> aac?.let { option(v, it, webm = false, seconds) } },
                    vp9?.let { v -> opus?.let { option(v, it, webm = true, seconds) } },
                    h264?.let { v -> aac?.let { option(v, it, webm = false, seconds) } },
                )
                // La más liviana; si no se sabe cuánto pesa alguna, la primera (AV1, VP9, H.264: de menor a mayor).
                val known = candidates.all { it.sizeBytes != null }
                if (known) candidates.minByOrNull { it.sizeBytes ?: Long.MAX_VALUE } else candidates.firstOrNull()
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

    private fun option(video: VideoStream, audio: VideoAudio, webm: Boolean, seconds: Long): DownloadOption {
        val exact = video.sizeBytes?.let { v -> audio.sizeBytes?.let { a -> v + a } }
        return DownloadOption(video, audio, webm, exact ?: estimate(video, audio, seconds), exactSize = exact != null)
    }

    private fun estimate(video: VideoStream, audio: VideoAudio, seconds: Long): Long? {
        val kbps = (video.bitrateKbps ?: return null) + (audio.bitrateKbps ?: 0)
        return (kbps.toLong() * BYTES_PER_KBIT * seconds).takeIf { seconds > 0 }
    }

    private const val MS_PER_SECOND = 1000L
    private const val BYTES_PER_KBIT = 125L
}
