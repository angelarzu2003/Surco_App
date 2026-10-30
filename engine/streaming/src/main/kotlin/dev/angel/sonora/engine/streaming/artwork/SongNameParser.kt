package dev.angel.sonora.engine.streaming.artwork

import java.text.Normalizer

/**
 * Convierte el nombre "sucio" de una canción (un archivo bajado de YouTube o de un sitio de descargas) en búsquedas
 * para los catálogos y en las palabras con las que se confirma el resultado:
 * - "y2mate.com - caravan_palace_aftermath_imCd-m32oAs" → "caravan palace aftermath" (sitio, id del video y "_").
 * - "Deat-of.bachelor-" → "Deat of bachelor" (guiones y puntos pegados son espacios; la falta de ortografía la
 *   tolera la búsqueda y [SongMatcher]).
 * - "Zero Imagine Dragons Lyrics Letra Español English Sub" → "Zero Imagine Dragons" (adornos de video).
 * - "ずっと真夜中でいいのに_『暗く黒く』MV（ZUTOMAYO - DARKEN）(MP3_320K)" → "ZUTOMAYO DARKEN" y
 *   "ずっと真夜中でいいのに 暗く黒く" (el nombre en otro alfabeto y el título entre comillas japonesas).
 * - "幼女戦記 OP - … "JINGO JUNGLE" by MYTH & ROID" → "MYTH & ROID JINGO JUNGLE".
 */
internal object SongNameParser {

    data class Parsed(
        /** Búsquedas a probar, de la más precisa a la más recortada; sin repetidas. */
        val queries: List<String>,
        /** Todas las palabras del nombre (normalizadas): un resultado se confirma contra ellas. */
        val words: List<String>,
        /** Las palabras del nombre sin adornos: lo que el resultado debería explicar. */
        val meaningful: List<String>,
        /** El id del video de YouTube que el sitio de descarga pegó al nombre, si lo trae. */
        val videoId: String? = null,
    ) {
        /** Une lo que dice el video de YouTube ([other], primero: es más confiable) con lo que dice el archivo. */
        fun plus(other: Parsed): Parsed = Parsed(
            queries = (other.queries + queries).distinctBy { it.lowercase() }.take(MAX_QUERIES),
            words = words + other.words,
            meaningful = other.meaningful,
            videoId = videoId,
        )
    }

    fun parse(title: String, artist: String): Parsed {
        val cleanTitle = clean(title)
        val cleanArtist = clean(artist)
        val full = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" - ")
        val words = words(full)
        val queries = buildList {
            altName(cleanTitle)?.let(::add)
            quotedTitle(cleanTitle, cleanArtist)?.let(::add)
            add(denoise(full))
            withoutFeaturing(denoise(full))?.let(::add)
            addAll(beforeBy(cleanTitle))
            // Por si una palabra "de adorno" era parte del título ("Video Killed the Radio Star").
            add(denoise(full, dropWords = false))
        }
        return Parsed(
            queries = queries.map { it.replace(SPACES, " ").trim() }
                .filter { words(it).isNotEmpty() }
                .distinctBy { it.lowercase() }
                .take(MAX_QUERIES),
            words = words,
            meaningful = words(denoise(full)).filterNot(::isNoise),
            videoId = videoId(title),
        )
    }

    /** El id del video en "y2mate.com - caravan_palace_aftermath_imCd-m32oAs" ("imCd-m32oAs"), o null. */
    fun videoId(title: String): String? = cleanAndVideoId(title).second

    /** Palabras sin acentos ni mayúsculas; las pegadas a un adorno ("shadowssub", "lyricssub") se separan. */
    fun words(text: String): List<String> = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        // "Don't" es una palabra ("dont"), no dos.
        .replace(APOSTROPHES, "")
        .lowercase()
        .split(NON_ALPHANUMERIC)
        .filter { it.isNotEmpty() }
        .flatMap(::splitGluedNoise)

    fun isNoise(word: String): Boolean = word in NOISE_WORDS

    /**
     * ¿El nombre se ve "sucio" aunque el archivo tenga etiquetas? Sitio de descarga, id de video, calidad, guiones
     * bajos, adornos de video ("(Official Video)", "Lyrics") o el artista repetido en el título ("Zedd - Candyman" con
     * artista "Zedd").
     */
    fun looksMessy(title: String, artist: String): Boolean {
        val trimmed = title.trim()
        val normalized = Normalizer.normalize(trimmed, Normalizer.Form.NFKC)
        val artistWords = words(artist).filter { it.length > 1 }
        val repeatsArtist = artistWords.isNotEmpty() && trimmed.contains(" - ") &&
            words(trimmed.substringBefore(" - ")).containsAll(artistWords)
        // "Video", "Audio" o "Music" pueden ser parte de un título; "Lyrics", "Letra" u "Official" no.
        val noise = words(trimmed).filter(::isNoise)
        return clean(normalized) != normalized.replace(SPACES, " ") ||
            noise.any { it in NEVER_IN_TITLES } || noise.size >= 2 ||
            NOISE_PHRASES.containsMatchIn(normalized) ||
            BRACKETS.findAll(normalized).any { isNoisy(it.value.drop(1).dropLast(1)) } ||
            repeatsArtist
    }

    /** Lo que nunca es parte del nombre: extensión, sitio de descargas, calidad, id del video y separadores. */
    private fun clean(text: String): String = cleanAndVideoId(text).first

    private fun cleanAndVideoId(text: String): Pair<String, String?> {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC)
            .replace(EXTENSION, "")
            .replace(COPY_SUFFIX, "")
        // y2mate.is: "Título-<id>-192k-1690000000".
        val downloaded = normalized.replace(DOWNLOAD_TAIL, "")
        val (result, videoId) = downloaded
            .replace(SITE_PREFIX, "")
            .replace(SITE, " ")
            .replace(QUALITY, " ")
            .let { splitVideoId(it, force = downloaded != normalized) }
        return result
            .replace('_', ' ')
            .replace(DASHES, " - ")
            .replace(GLUED_SEPARATOR, " ")
            .replace(EDGE_SEPARATORS, "")
            .replace(SPACES, " ")
            .trim() to videoId
    }

    /**
     * El id de 11 caracteres que los sitios de descarga pegan al final ("_imCd-m32oAs", "-qMnzO69fr8", "[dQw4w9WgXcQ]").
     * Solo en nombres sin espacios (estilo y2mate) o entre corchetes, y si tiene mayúsculas, números o guiones: una
     * palabra normal de 11 letras no se toca.
     */
    private fun splitVideoId(text: String, force: Boolean): Pair<String, String?> {
        BRACKETED_ID.find(text)?.let { return text.removeRange(it.range) to it.groupValues[1] }
        val tail = TAIL_ID.find(text)
            ?.takeIf { force || !text.trim().contains(' ') }
            ?.takeIf { match -> match.groupValues[1].any { it.isUpperCase() || it.isDigit() || it == '-' } }
        return if (tail != null) text.substring(0, tail.range.first) to tail.groupValues[1] else text to null
    }

    /** "(ZUTOMAYO - DARKEN)": el nombre en letras latinas dentro de un paréntesis, típico de los videos japoneses. */
    private fun altName(title: String): String? = PARENTHESES.findAll(title)
        .map { it.groupValues[1] }
        .firstOrNull { inner -> inner.contains(" - ") && inner.any { it in 'A'..'Z' || it in 'a'..'z' } && !isNoisy(inner) }
        ?.let(::denoise)

    /** 『暗く黒く』, 「…」 o "…": el título; el artista va antes del título o después de "by". */
    private fun quotedTitle(title: String, artist: String): String? {
        val match = QUOTED.findAll(title).firstOrNull { !isNoisy(it.groupValues[1]) } ?: return null
        val quoted = match.groupValues[1]
        val by = BY_ARTIST.find(title)?.groupValues?.get(1)
        val before = title.substring(0, match.range.first).substringAfterLast(" - ").let(::denoise)
        val who = artist.ifBlank { by ?: before }
        return "${denoise(who)} ${denoise(quoted)}"
    }

    /** "… Opening FULL VORACITY by MYTH & ROID": el artista y las últimas palabras antes de "by" (sin adornos). */
    private fun beforeBy(title: String): List<String> {
        val match = BY_ARTIST.find(title) ?: return emptyList()
        val artist = denoise(match.groupValues[1])
        val before = title.substring(0, match.range.first).replace(BRACKETS, " ").split(' ').filter { it.isNotBlank() && !isNoisyWord(it) }
            .filter { it != "-" }
        return listOf(1, 2).filter { before.size >= it }.map { "$artist ${before.takeLast(it).joinToString(" ")}" }
    }

    /** "caravan palace ft charles x about you" → "caravan palace about you": quita al invitado (hasta dos palabras). */
    private fun withoutFeaturing(text: String): String? {
        val match = FEATURING.find(text) ?: return null
        return text.removeRange(match.range).takeIf { it.isNotBlank() }
    }

    /**
     * Quita los paréntesis de adornos ("(Official Video)", "「FULL」"), las comillas, las frases de adorno ("album
     * version", "with lyrics") y, con [dropWords], las palabras de adorno sueltas ("lyrics", "letra", "mv").
     */
    private fun denoise(text: String, dropWords: Boolean = true): String {
        val withoutBrackets = BRACKETS.replace(text) { group ->
            val inner = group.value.drop(1).dropLast(1)
            if (isNoisy(inner)) " " else " $inner "
        }.replace(NOISE_PHRASES, " ")
        return withoutBrackets.split(' ', '/')
            .filter { it.isNotBlank() && it != "-" && !(dropWords && isNoisyWord(it)) }
            .joinToString(" ")
    }

    private fun isNoisy(text: String): Boolean {
        val words = words(text)
        return words.isNotEmpty() && (words.any { it in BRACKET_NOISE } || words.all(::isNoise))
    }

    private fun isNoisyWord(word: String): Boolean {
        val parts = words(word)
        return parts.isNotEmpty() && parts.all(::isNoise)
    }

    private fun splitGluedNoise(word: String): List<String> {
        if (word in NOISE_WORDS) return listOf(word)
        val suffix = GLUED_SUFFIXES.firstOrNull { word.endsWith(it) && word.length - it.length >= MIN_GLUED_ROOT } ?: return listOf(word)
        return splitGluedNoise(word.removeSuffix(suffix)) + suffix
    }

    private const val MAX_QUERIES = 6
    private const val MIN_GLUED_ROOT = 3

    /** Palabras que agregan los videos y los sitios de descarga; nunca identifican la canción. */
    private val NOISE_WORDS = setOf(
        "official", "oficial", "officiel", "video", "videoclip", "clip", "audio", "lyric", "lyrics", "letra", "letras",
        "sub", "subs", "subtitulado", "subtitulada", "subtitulos", "legendado", "legendada", "traducido", "traducida",
        "traduccion", "espanol", "espaol", "esp", "english", "eng", "ingles", "hd", "hq", "4k", "1080p", "720p", "480p",
        "mv", "pv", "m", "v", "visualizer", "op", "opening", "y2mate", "mp3", "kbps", "amv",
    )

    /** Adornos de varias palabras: sueltas pueden ser parte de un título ("Music", "With or Without You"). */
    private val NOISE_PHRASES = Regex(
        "\\b(official music video|music video|lyric video|album version|original mix|with lyrics|con letra|tv size|" +
            "(?:op|opening|ending|ed) full|full (?:version|ver)|video oficial|clip officiel)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Adornos que nunca forman parte del título de una canción. */
    private val NEVER_IN_TITLES = setOf(
        "official", "oficial", "officiel", "lyric", "lyrics", "letra", "letras", "sub", "subs", "subtitulado",
        "legendado", "legendada", "traducida", "espaol", "hd", "hq", "4k", "1080p", "720p", "mv", "y2mate", "mp3", "kbps",
    )

    /** Si un paréntesis trae alguna de estas, todo el paréntesis es adorno ("(Official Music Video)", "[Sub Español]"). */
    private val BRACKET_NOISE = setOf(
        "official", "oficial", "officiel", "video", "videoclip", "audio", "lyric", "lyrics", "letra", "sub", "subs",
        "subtitulado", "legendado", "traducida", "espanol", "english", "hd", "hq", "4k", "mv", "pv", "visualizer", "full",
    )

    private val GLUED_SUFFIXES = listOf("sub", "lyrics", "letra", "esp")

    private val EXTENSION = Regex("\\.(mp3|m4a|aac|flac|ogg|opus|wav|wma|webm|mp4)$", RegexOption.IGNORE_CASE)
    private val COPY_SUFFIX = Regex("(?<=\\))_\\d{1,2}\\s*$|\\s*\\(\\d{1,2}\\)\\s*$|\\s+-\\s+(copy|copia)\\s*$", RegexOption.IGNORE_CASE)
    private const val DOMAIN = "(?:www\\.)?[\\w-]+(?:\\.[\\w-]+)*\\.(?:com|net|org|cc|io|to|me|ru|info|co|biz|app|tv|fm|is|ch|lol|cx)"
    private val SITE_PREFIX = Regex("^\\s*$DOMAIN\\s*[-–—_|]\\s*", RegexOption.IGNORE_CASE)
    private val SITE = Regex("[(\\[]?\\b$DOMAIN\\b[)\\]]?", RegexOption.IGNORE_CASE)
    private val DOWNLOAD_TAIL = Regex("-\\d{2,3}k-\\d{9,13}$", RegexOption.IGNORE_CASE)
    private val QUALITY = Regex(
        "[(\\[]?\\b(?:mp3|m4a|aac|opus|ogg)[ _-]?\\d{2,3}\\s?k(?:bps)?\\b[)\\]]?|\\b\\d{2,3}\\s?kbps\\b",
        RegexOption.IGNORE_CASE,
    )
    private val BRACKETED_ID = Regex("\\s*\\[([A-Za-z0-9_-]{11})]")
    private val TAIL_ID = Regex("[_-]([A-Za-z0-9_-]{11})$")
    private val DASHES = Regex("\\s+[–—]\\s+")
    private val GLUED_SEPARATOR = Regex("(?<=[\\p{L}\\p{N}])[.-](?=[\\p{L}])|(?<=[\\p{L}])-(?=[\\p{N}])")
    private val EDGE_SEPARATORS = Regex("^[\\s.\\-]+|[\\s.\\-]+$")
    private val SPACES = Regex("\\s+")
    private val PARENTHESES = Regex("[(\\[]([^()\\[\\]]+)[)\\]]")
    private val BRACKETS = Regex("[(\\[【「『\"“][^()\\[\\]【】「」『』\"“”]*[)\\]】」』\"”]")
    private val QUOTED = Regex("[「『\"“]([^「」『』\"“”]+)[」』\"”]")
    private val BY_ARTIST = Regex("\\bby\\s+(.+?)\\s*$", RegexOption.IGNORE_CASE)
    private val FEATURING = Regex("\\b(?:ft|feat|featuring)\\.?\\s+\\S+(?:\\s+\\S+)?", RegexOption.IGNORE_CASE)
    private val APOSTROPHES = Regex("(?<=\\p{L})['’´`](?=\\p{L})")
    private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
    private val DIACRITICS = Regex("\\p{Mn}+")
}
