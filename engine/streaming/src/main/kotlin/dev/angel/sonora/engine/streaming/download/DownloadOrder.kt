package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.model.StreamCandidate

/**
 * Lo que se pidió en una descarga, escrito también en sus etiquetas: WorkManager no deja leer los datos de un trabajo
 * que espera, y hacen falta para cambiarle las condiciones (Wi-Fi, cargador) sin perder el formato elegido.
 */
internal data class DownloadOrder(val trackId: Long, val automatic: Boolean, val mime: String?, val kbps: Int, val bits: Int) {

    fun tags(): List<String> = listOfNotNull(
        "$SONG$trackId",
        AUTOMATIC.takeIf { automatic },
        mime?.let { "$FORMAT$kbps:$bits:$it" },
    )

    companion object {
        private const val SONG = "cancion:"
        private const val AUTOMATIC = "automatica"
        private const val FORMAT = "formato:"
        private const val FORMAT_PARTS = 3

        fun of(trackId: Long, automatic: Boolean, preferred: StreamCandidate?) =
            DownloadOrder(trackId, automatic, preferred?.mimeType, preferred?.bitrateKbps ?: 0, preferred?.bitDepth ?: 0)

        /** null si el trabajo es de una versión que todavía no ponía etiquetas. */
        fun fromTags(tags: Set<String>): DownloadOrder? {
            val id = tags.firstNotNullOfOrNull { it.after(SONG)?.toLongOrNull() } ?: return null
            val format = tags.firstNotNullOfOrNull {
                it.after(FORMAT)
            }?.split(':', limit = FORMAT_PARTS)?.takeIf { it.size == FORMAT_PARTS }
            return DownloadOrder(
                trackId = id,
                automatic = AUTOMATIC in tags,
                mime = format?.get(2),
                kbps = format?.get(0)?.toIntOrNull() ?: 0,
                bits = format?.get(1)?.toIntOrNull() ?: 0,
            )
        }

        private fun String.after(prefix: String): String? = takeIf { it.startsWith(prefix) }?.removePrefix(prefix)
    }
}
