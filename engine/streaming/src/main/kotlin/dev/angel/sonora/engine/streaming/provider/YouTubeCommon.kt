package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.model.StreamCandidate

/** Utilidades compartidas por los planes de YouTube (A, B y C). */
object YouTubeCommon {
    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val WATCH_ID = Regex("[?&]v=([A-Za-z0-9_-]{11})")
    private val GOOGLE_THUMB_SIZE = Regex("=w\\d+-h\\d+")
    private const val THUMB_SIZE = "=w1000-h1000"

    fun isVideoId(id: String): Boolean = VIDEO_ID.matches(id)

    /** "/watch?v=abc" o una URL completa → "abc". */
    fun videoIdFromUrl(url: String): String? = WATCH_ID.find(url)?.groupValues?.get(1) ?: url.takeIf(::isVideoId)

    /** Las miniaturas de YouTube Music piden un tamaño en la URL; se pide uno apto para portada. */
    fun largerThumbnail(url: String?): String? = url?.replace(GOOGLE_THUMB_SIZE, THUMB_SIZE)

    /** Mejor primero: más bitrate y, a igual bitrate, Opus antes que AAC (rinde más por kbps). */
    fun sortBest(candidates: List<StreamCandidate>): List<StreamCandidate> = candidates.sortedWith(
        compareByDescending<StreamCandidate> { it.bitrateKbps ?: 0 }.thenByDescending { it.mimeType?.contains("opus") == true },
    )

    /** "Artista - Título (Official Video)" → título y artista limpios cuando el canal no es el artista. */
    fun cleanTitle(title: String): String = title
        .replace(Regex("\\s*[(\\[](official|oficial|lyric|lyrics|audio|video|visualizer|hd|4k)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "")
        .trim()

    /** Quita " - Topic" de los canales automáticos de YouTube Music. */
    fun cleanArtist(channel: String): String = channel.removeSuffix(" - Topic").trim()

    /**
     * El artista con los invitados que YouTube solo pone en el título (pedido del dueño, 28/11: en "Starboy (feat. Daft
     * Punk)" solo salía The Weeknd): "The Weeknd feat. Daft Punk". Con "feat." el resto de la app ya cuenta a cada uno
     * por separado (Acceso rápido, recomendaciones, página del artista); con una coma se partirían nombres como
     * "Tyler, The Creator".
     */
    fun creditedArtist(channel: String, title: String): String {
        val artist = cleanArtist(channel)
        if (artist.isBlank()) return artist
        val known = artist.lowercase()
        val guests = GUESTS.findAll(title)
            .flatMap { match -> match.groupValues[1].ifBlank { match.groupValues[2] }.split(NAME_SEPARATORS) }
            .map { it.trim() }
            .filter { it.isNotEmpty() && !known.contains(it.lowercase()) && !NOT_A_GUEST.containsMatchIn(it) }
            .distinctBy { it.lowercase() }
            .toList()
        return if (guests.isEmpty()) artist else "$artist feat. ${guests.joinToString(", ")}"
    }

    /** "(feat. X)", "[ft. X]", "(with X)", "(con X)" o "… ft. X" al final del título. */
    private val GUESTS = Regex(
        "[(\\[]\\s*(?:feat\\.?|ft\\.?|featuring|with|con)\\s+([^)\\]]+)[)\\]]|\\s(?:feat\\.?|ft\\.?|featuring)\\s+([^()\\[\\]]+)$",
        RegexOption.IGNORE_CASE,
    )
    private val NAME_SEPARATORS = Regex("\\s*(?:,|&|\\band\\b|\\by\\b|\\bx\\b)\\s*", RegexOption.IGNORE_CASE)

    /** "(with lyrics)", "(con letra)": no son personas. */
    private val NOT_A_GUEST = Regex(
        "\\b(lyrics?|letra|subt[ií]tulos?|sub|audio|video|remix|version|versi[oó]n|edit|mix|instrumental)\\b",
        RegexOption.IGNORE_CASE,
    )
}
