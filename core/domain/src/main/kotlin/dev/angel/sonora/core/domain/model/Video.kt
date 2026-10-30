package dev.angel.sonora.core.domain.model

/** Un video de YouTube en una lista de resultados (búsqueda o relacionados). */
data class VideoResult(
    val id: String,
    val title: String,
    val channel: String,
    /** 0 si es en vivo o no se sabe. */
    val durationMs: Long,
    val thumbnailUrl: String?,
    val views: Long? = null,
    /** Texto de YouTube, p. ej. "hace 3 años". */
    val uploaded: String? = null,
    val isLive: Boolean = false,
)

/** Una calidad de imagen (sin sonido): se reproduce junto a [VideoDetails.audio]. */
data class VideoStream(
    val height: Int,
    val fps: Int,
    /** "avc1.640028", "vp9", "av01…": el reproductor elige el que el teléfono decodifica. */
    val codec: String,
    val url: String,
    val mimeType: String?,
    val bitrateKbps: Int? = null,
) {
    /** "1080p", "1080p60". */
    val label: String get() = if (fps > HIGH_FPS) "${height}p$fps" else "${height}p"

    private companion object {
        const val HIGH_FPS = 30
    }
}

/**
 * Una pista de sonido. Muchos videos traen varias: la original y doblajes (YouTube dobla solo algunos videos con
 * voz artificial). [language] es el nombre del idioma para mostrar; [trackId] distingue las pistas.
 */
data class VideoAudio(
    val url: String,
    val mimeType: String?,
    val bitrateKbps: Int?,
    val trackId: String? = null,
    val language: String? = null,
    val kind: AudioKind = AudioKind.ORIGINAL,
)

enum class AudioKind { ORIGINAL, DUBBED, DESCRIPTIVE, OTHER }

data class VideoDetails(
    val id: String,
    val title: String,
    val channel: String,
    val durationMs: Long,
    val description: String,
    val thumbnailUrl: String?,
    val views: Long?,
    /** Calidades de solo imagen, de mayor a menor. */
    val streams: List<VideoStream>,
    /** La pista que suena por defecto: la original del video (nunca un doblaje). */
    val audio: VideoAudio?,
    /** Imagen y sonido juntos (suele ser 360p): si no hay audio aparte. */
    val muxed: VideoStream?,
    /** Lista HLS: para videos en vivo y como respaldo. */
    val hlsUrl: String?,
    val related: List<VideoResult>,
    /** Una por idioma (la original primero); con una sola no hay nada que elegir. */
    val audioTracks: List<VideoAudio> = listOfNotNull(audio),
)

/** Reconoce un video de YouTube en un enlace o texto compartido. */
object VideoLinks {
    private val PATTERNS = listOf(
        Regex("""(?:youtube\.com|youtube-nocookie\.com)/(?:watch\?(?:.*&)?v=|shorts/|live/|embed/|v/)([\w-]{11})"""),
        Regex("""youtu\.be/([\w-]{11})"""),
    )
    private val BARE_ID = Regex("""^[\w-]{11}$""")

    /** El id de 11 caracteres, o null si [text] no es un enlace de video (las listas sin video no cuentan). */
    fun videoId(text: String): String? {
        val trimmed = text.trim()
        PATTERNS.firstNotNullOfOrNull { it.find(trimmed)?.groupValues?.get(1) }?.let { return it }
        // Un id suelto solo si parece id (tiene números o símbolos): "Despacito1" no es un id, "dQw4w9WgXcQ" sí.
        return trimmed.takeIf { BARE_ID.matches(it) && it.any { c -> c.isDigit() || c == '-' || c == '_' } && it.any(Char::isUpperCase) }
    }
}

/** Un tramo del video que la comunidad de SponsorBlock marcó para saltar. */
data class SkipSegment(val startMs: Long, val endMs: Long, val category: SkipCategory)

/** Las que se saltan solas: patrocinio, autopromoción del canal y "suscríbete / dale like". */
enum class SkipCategory { SPONSOR, SELF_PROMO, INTERACTION }
