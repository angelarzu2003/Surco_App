package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.model.AudioCodec
import dev.angel.sonora.core.domain.model.StreamCandidate
import java.io.IOException
import kotlin.math.abs

/**
 * El formato que se eligió en "Opciones de calidad". Se compara por códec y no por el texto del tipo: cada plan lo escribe
 * a su manera ("audio/webm; codecs=\"opus\"", "audio/webm"), y por esa diferencia se bajaba otro.
 */
internal data class WantedFormat(val mime: String, val kbps: Int, val bits: Int) {
    private val codec = AudioCodec.fromMimeType(mime)

    val name: String get() = codec.displayName.ifEmpty { mime }

    fun accepts(candidate: StreamCandidate): Boolean =
        if (codec == AudioCodec.OTHER) candidate.mimeType == mime else candidate.codec == codec

    /**
     * De las que son de este formato, los bits y el bitrate más cercanos (al volver a pedirlo, YouTube puede reportar 48
     * en vez de 50 kbps; no por eso se baja el de 160). null si no hay ninguna.
     */
    fun closest(options: List<StreamCandidate>): StreamCandidate? = options.filter(::accepts)
        .minWithOrNull(compareBy<StreamCandidate> { abs((it.bitDepth ?: 0) - bits) }.thenBy { abs((it.bitrateKbps ?: 0) - kbps) })
}

/** Ningún plan dio la canción en el formato elegido. No se baja en otro: se eligió ese (el mensaje se ve en Descargas). */
internal class FormatUnavailableException(format: WantedFormat) : IOException("No se consiguió en ${format.name}")
