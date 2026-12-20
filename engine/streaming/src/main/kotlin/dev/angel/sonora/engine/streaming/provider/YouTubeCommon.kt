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

    /**
     * Quita " - Topic" de los canales automáticos de YouTube Music y el "Oficial" que algunos artistas le pegan a su canal
     * ("OficialMana", "Xavi Oficial", "AleksSyntek.Oficial", "Jarabe de Palo (Oficial)").
     */
    fun cleanArtist(channel: String): String {
        val name = channel.removeSuffix(" - Topic").trim()
        return name.replace(OFFICIAL_PREFIX, "").replace(OFFICIAL_SUFFIX, "").trim().ifBlank { name }
    }

    /** "Bad Bunny - Yonaguni" del canal de Bad Bunny → "Yonaguni": el artista ya va aparte. */
    fun songTitle(title: String, artist: String): String {
        val parts = title.split(TITLE_DASH, limit = 2)
        if (parts.size < 2) return title
        val who = plainKey(artist.substringBefore(" feat. "))
        return if (who.isNotEmpty() && plainKey(parts[0]) == who && parts[1].isNotBlank()) parts[1].trim() else title
    }

    /**
     * El artista con los invitados que YouTube solo pone en el título (pedido del dueño, 28/11: en "Starboy (feat. Daft
     * Punk)" solo salía The Weeknd): "The Weeknd feat. Daft Punk". Con "feat." el resto de la app ya cuenta a cada uno
     * por separado (Acceso rápido, recomendaciones, página del artista); con una coma se partirían nombres como
     * "Tyler, The Creator".
     *
     * [channelIsArtist]: el nombre ya es el artista y no un canal (la búsqueda de canciones de YouTube Music lo da de su
     * ficha). Ahí el guion del título es parte del título: "ブルーチーズ - Blue Cheese" de Mulasaki Ima quedaba con
     * "ブルーチーズ" de artista y no salía al buscar "blue cheese mulasaki ima" (16/12).
     */
    fun creditedArtist(channel: String, title: String, channelIsArtist: Boolean = false): String {
        val artist = if (channelIsArtist) cleanArtist(channel) else uploaderArtist(channel, title)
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

    /**
     * Quién canta según el canal que lo subió. Muchos canales suben música de otros ("Ryuu Music", "Daily Earfood",
     * canales de letras): ahí el artista va antes del guion del título ("PSYQUI - Vital Error"). Si el canal no aparece
     * en ninguna de las dos partes del título, se toma lo de antes del guion. Los canales automáticos de YouTube Music
     * ("… - Topic") son siempre el artista, aunque el título tenga guion ("Song - Remix").
     */
    private fun uploaderArtist(channel: String, title: String): String {
        val artist = cleanArtist(channel)
        if (channel.trim().endsWith(TOPIC)) return artist
        val parts = title.split(TITLE_DASH, limit = 2)
        if (parts.size < 2) return artist
        val left = parts[0].trim()
        val key = plainKey(artist)
        // El canal es el mismo artista escrito de otra forma ("OllyMursVEVO" y "Olly Murs - …"): el nombre del título.
        if (key.isNotEmpty() && plainKey(left) == key) return left
        val uploaderNamed = key.isNotEmpty() && (plainKey(left).contains(key) || plainKey(parts[1]).contains(key))
        return if (left.isNotEmpty() && left.length <= MAX_ARTIST_CHARS && !uploaderNamed) left else artist
    }

    /** Sin mayúsculas, acentos, espacios ni signos, ni el sufijo de canal ("OllyMursVEVO" → "ollymurs"). */
    private fun plainKey(text: String): String = text.lowercase().replace(CHANNEL_SUFFIX, "").replace(NOT_WORD, "")

    private const val TOPIC = " - Topic"
    private const val MAX_ARTIST_CHARS = 60

    // "OficialMana" sí, "Oficialmente" no: después de "Oficial" debe venir una mayúscula o un espacio.
    private val OFFICIAL_PREFIX = Regex("""^(?i:oficial|official)(?=[A-Z]|\s)\s*""")
    private val OFFICIAL_SUFFIX = Regex("""[ ._-]*[(\[]?(oficial|official)[)\]]?$""", RegexOption.IGNORE_CASE)
    private val TITLE_DASH = Regex("\\s[-–—]\\s")
    private val CHANNEL_SUFFIX = Regex("(vevo|official|oficial)$")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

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
