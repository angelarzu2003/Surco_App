package dev.angel.sonora.core.domain.streaming

import dev.angel.sonora.core.domain.model.AudioCodec
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.TrackId
import kotlin.math.abs
import kotlin.math.max

/**
 * Un formato elegido que todavía no está en el teléfono, o que no se logró. Hace falta aparte de la lista de descargas:
 * si la canción ya tenía archivo, ahí sigue "descargada" con el de antes hasta que el nuevo esté completo.
 */
data class FormatRequest(
    val trackId: TrackId,
    val mimeType: String,
    val bitrateKbps: Int?,
    val bitDepth: Int?,
    val running: Boolean = false,
    val failed: Boolean = false,
)

/** Cómo va la descarga de una versión concreta de una canción. */
sealed interface VersionDownload {
    /** En la cola: espera su turno, el Wi-Fi o el cargador. */
    data object Waiting : VersionDownload

    /** [progress] de 0 a 1; null si no se sabe cuánto falta. */
    data class Running(val progress: Float?) : VersionDownload

    data object Done : VersionDownload

    data object Failed : VersionDownload
}

/** Cómo va lo que se pidió de una canción; null si no se pidió nada (o ya se borró). */
fun versionDownload(download: Download?, request: FormatRequest?): VersionDownload? = when {
    download == null -> null

    request == null -> download.version

    request.failed -> VersionDownload.Failed

    // Con el archivo de antes todavía guardado, la lista de descargas no dice cuánto va el nuevo.
    request.running -> VersionDownload.Running(download.progress.takeIf { download.state == DownloadState.RUNNING })

    else -> VersionDownload.Waiting
}

/** De cada opción de "Opciones de calidad", cómo va; las que no están ni se pidieron no aparecen. */
fun versionDownloads(
    options: List<QualityOption>,
    downloads: List<Download>,
    requests: List<FormatRequest>,
): Map<QualityOption, VersionDownload> = buildMap {
    options.filter { it.remote != null }.groupBy { it.remote?.uri }.forEach { (uri, formats) ->
        val download = downloads.firstOrNull { it.track.uri == uri } ?: return@forEach
        val onPhone = download.file?.let { formats.closestTo(it.mimeType, it.bitrateKbps, it.bitDepth) }
        if (onPhone != null) put(onPhone, VersionDownload.Done)
        val request = requests.firstOrNull { it.trackId == download.track.id } ?: return@forEach
        val chosen = formats.closestTo(request.mimeType, request.bitrateKbps, request.bitDepth) ?: return@forEach
        versionDownload(download, request)?.let { put(chosen, it) }
    }
}

private val Download.version: VersionDownload
    get() = when (state) {
        DownloadState.QUEUED -> VersionDownload.Waiting
        DownloadState.RUNNING -> VersionDownload.Running(progress)
        DownloadState.DONE -> VersionDownload.Done
        DownloadState.FAILED -> VersionDownload.Failed
    }

/** La opción que es de ese formato; al volver a preguntar, la fuente puede decir 48 en vez de 50 kbps. */
private fun List<QualityOption>.closestTo(mimeType: String?, kbps: Int?, bits: Int?): QualityOption? =
    filter { it.candidate.isFormat(mimeType, kbps, bits) }.minByOrNull { abs((it.candidate.bitrateKbps ?: 0) - (kbps ?: 0)) }

private fun StreamCandidate.isFormat(otherMime: String?, kbps: Int?, bits: Int?): Boolean = when {
    codec != AudioCodec.fromMimeType(otherMime) -> false
    codec == AudioCodec.OTHER -> mimeType == otherMime
    codec.isLossless -> bitDepth == null || bits == null || bitDepth == bits
    else -> isAbout(bitrateKbps, kbps)
}

/** Casi el mismo bitrate; si alguno no se sabe, no se descarta. */
private fun isAbout(one: Int?, other: Int?): Boolean = one == null || other == null || abs(one - other) <= max(one, other) * KBPS_TOLERANCE

private const val KBPS_TOLERANCE = 0.15
