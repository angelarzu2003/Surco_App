package dev.angel.sonora.core.domain.model

enum class AudioCodec(val displayName: String, val isLossless: Boolean) {
    FLAC("FLAC", true),
    ALAC("ALAC", true),
    WAV("WAV", true),
    MP3("MP3", false),
    AAC("AAC", false),
    OPUS("Opus", false),
    VORBIS("Vorbis", false),
    OTHER("", false),
    ;

    companion object {
        /** Palabras del tipo MIME que identifican cada códec. El orden importa: "ogg; codecs=opus" es Opus. */
        private val MIME_KEYWORDS = listOf(
            FLAC to listOf("flac"),
            ALAC to listOf("alac"),
            WAV to listOf("wav", "pcm"),
            MP3 to listOf("mpeg", "mp3"),
            OPUS to listOf("opus"),
            VORBIS to listOf("ogg", "vorbis"),
            AAC to listOf("aac", "mp4", "m4a"),
            // Último recurso: el audio WebM de YouTube es Opus aunque el tipo llegue sin "codecs=" (Vorbis ya se revisó).
            OPUS to listOf("webm"),
        )

        fun fromMimeType(mimeType: String?): AudioCodec {
            val mime = mimeType?.lowercase() ?: return OTHER
            return MIME_KEYWORDS.firstOrNull { (_, keywords) -> keywords.any { it in mime } }?.first ?: OTHER
        }
    }
}

/** Niveles de la tabla "Indicador de calidad al reproducir" del plan. */
enum class QualityLevel {
    HI_RES,
    LOSSLESS,
    HIGH,
    STANDARD,
    LOW,
    UNKNOWN,
}

object QualityClassifier {
    private const val CD_SAMPLE_RATE_MAX_HZ = 48_000
    private const val HI_RES_MIN_BIT_DEPTH = 24
    private const val HIGH_MIN_KBPS = 256
    private const val STANDARD_MIN_KBPS = 160
    private const val BITS_PER_BYTE = 8

    /** Bitrates con que se suele codificar; la tabla del plan se refiere a estos valores. */
    private val NOMINAL_KBPS = listOf(96, 128, 160, 192, 256, 320)

    /** Con bitrate variable el promedio queda algo por debajo del nominal (un Opus 160 mide ~150). */
    private const val VBR_TOLERANCE = 0.9

    /** Si el bitrate medido está hasta un 10 % por debajo de un nominal, se clasifica como ese nominal. */
    fun nominalKbps(measuredKbps: Int): Int =
        NOMINAL_KBPS.firstOrNull { measuredKbps < it && measuredKbps >= it * VBR_TOLERANCE } ?: measuredKbps

    fun classify(codec: AudioCodec, bitDepth: Int?, sampleRateHz: Int?, bitrateKbps: Int?): QualityLevel {
        if (codec.isLossless) {
            val hiResDepth = bitDepth != null && bitDepth >= HI_RES_MIN_BIT_DEPTH
            val hiResRate = sampleRateHz != null && sampleRateHz > CD_SAMPLE_RATE_MAX_HZ
            return if (hiResDepth || hiResRate) QualityLevel.HI_RES else QualityLevel.LOSSLESS
        }
        val kbps = bitrateKbps?.let(::nominalKbps) ?: return QualityLevel.UNKNOWN
        return when {
            kbps >= HIGH_MIN_KBPS -> QualityLevel.HIGH
            kbps >= STANDARD_MIN_KBPS -> QualityLevel.STANDARD
            else -> QualityLevel.LOW
        }
    }

    /** Bitrate real a partir del tamaño y la duración (tamaño × 8 / duración). */
    fun estimateBitrateKbps(sizeBytes: Long?, durationMs: Long): Int? {
        if (sizeBytes == null || sizeBytes <= 0 || durationMs <= 0) return null
        // bytes × 8 = bits; bits / ms = kbit/s.
        return (sizeBytes * BITS_PER_BYTE / durationMs).toInt()
    }
}

/** Formato que reporta el reproductor para lo que está sonando. */
data class StreamFormat(val mimeType: String?, val sampleRateHz: Int?, val bitrateKbps: Int?, val channelCount: Int?)
