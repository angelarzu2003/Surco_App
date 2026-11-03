package dev.angel.sonora.engine.streaming.download

/**
 * Lo que dice el propio archivo, sin creerle al servidor. Rechaza solo lo que claramente no es audio (una página, un
 * JSON, un ejecutable): hay MP3 válidos que empiezan con basura, y esos no deben dejar de bajarse.
 */
internal object AudioContent {
    const val HEAD_BYTES = 16
    private const val TEXT_MIN_BYTES = 8
    private const val PRINTABLE_FIRST = 0x20
    private const val PRINTABLE_LAST = 0x7E
    private const val BITS_PER_BYTE = 8L
    private const val MS_PER_SECOND = 1_000L
    private const val BITS_PER_KBIT = 1_000L
    private const val MIN_CHECKED_DURATION_MS = 30_000L

    /** Ningún formato de música llega tan bajo: un archivo así está cortado o es otra cosa. */
    private const val MIN_PLAUSIBLE_KBPS = 8L

    private val TEXT_CONTROLS = setOf('\t'.code, '\n'.code, '\r'.code)

    private val NOT_AUDIO = listOf(
        "%PDF".encodeToByteArray(),
        "PK".encodeToByteArray(),
        "MZ".encodeToByteArray(),
        byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()),
    )

    /** [head]: los primeros bytes del archivo. */
    fun isClearlyNotAudio(head: ByteArray): Boolean {
        if (NOT_AUDIO.any { magic -> head.size >= magic.size && magic.indices.all { head[it] == magic[it] } }) return true
        // Los contenedores de audio llevan bytes binarios enseguida; HTML, JSON y XML son texto de principio a fin.
        return head.size >= TEXT_MIN_BYTES && head.all { byte ->
            val code = byte.toInt() and 0xFF
            code in PRINTABLE_FIRST..PRINTABLE_LAST || code in TEXT_CONTROLS
        } && !head.looksLikeTaggedAudio()
    }

    /** ¿Tan pocos bytes para esa duración que no puede ser la canción completa? Sin duración conocida no se opina. */
    fun isTooSmall(bytes: Long, durationMs: Long): Boolean {
        if (durationMs < MIN_CHECKED_DURATION_MS) return false
        return bytes * BITS_PER_BYTE * MS_PER_SECOND / durationMs < MIN_PLAUSIBLE_KBPS * BITS_PER_KBIT
    }

    /** Una etiqueta ID3 o la firma de FLAC/Ogg pueden ir seguidas de texto (título, comentarios). */
    private fun ByteArray.looksLikeTaggedAudio(): Boolean {
        val start = decodeToString(0, minOf(size, 4))
        return start.startsWith("ID3") || start == "fLaC" || start == "OggS"
    }
}
