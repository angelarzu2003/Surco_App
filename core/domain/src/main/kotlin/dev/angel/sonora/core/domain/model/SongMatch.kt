package dev.angel.sonora.core.domain.model

import kotlin.math.abs

/**
 * ¿Este resultado de internet es la canción del archivo? Para descifrar el nombre real de las canciones del teléfono
 * ("Limpiar nombres" y la identificación automática para la IA, ADR 0035). Afinado con las 521 canciones del dueño
 * (29/11): de 75 % a 88 % con nombre real, ya sin karaokes, covers ni títulos parecidos.
 */
object SongMatch {

    /** Lo que se escoge: artista y título limpios, el video (si es de YouTube) y qué tan bien coincide. */
    data class Found(val artist: String, val title: String, val youtubeId: String?, val score: Float)

    /**
     * El mejor de [results] (en el orden de la búsqueda) para el archivo [artist] / [title] (de [durationMs]); null si
     * ninguno convence.
     *
     * - Casi todas las palabras del título del resultado (75 %) y la mitad de las de su artista (o uno de sus artistas
     *   completo) tienen que estar en el nombre del archivo: "Shape of You" de Ed Sheeran sí; un cover de otro canal, no.
     * - Del resultado se prueba también el título sin lo de entre paréntesis ("Sugar (feat. Francesco Yates)") y, si es
     *   "japonés - romaji", cada parte ("ヒューマノイド - Humanoid").
     * - Una palabra cuenta aunque tenga un error ("Pibull" = Pitbull) y junto o separado ("Cold Play" = Coldplay).
     * - Si el archivo no dice artista: el título completo y la misma duración (±3 s; de una palabra, ±1.5 s), o el primer
     *   resultado con el título completo aunque dure un poco distinto.
     */
    fun best(artist: String, title: String, durationMs: Long, results: List<RemoteTrack>): Found? {
        val wanted = SongNames.words(SongNames.searchQuery(artist, title))
        if (wanted.isEmpty()) return null
        val cleanArtist = SongNames.cleanArtist(artist)
        val fileArtistLatin = LATIN.containsMatchIn(cleanArtist.ifBlank { DASH.split(SongNames.cleanTitle(title), 2).first() })
        val fileHasArtist = (cleanArtist.isNotBlank() && !cleanArtist.equals(SongNames.cleanTitle(title), ignoreCase = true)) ||
            SPLIT.containsMatchIn(SongNames.cleanTitle(title))
        val cover = COVER.containsMatchIn("$artist $title")
        return results.flatMapIndexed { rank, result ->
            if (JUNK.containsMatchIn("${result.artist} ${result.title}")) return@flatMapIndexed emptyList()
            val gap = if (durationMs > 0 && result.durationMs > 0) abs(durationMs - result.durationMs) else Long.MAX_VALUE
            forms(result).mapNotNull { (a, t) ->
                // "長瀬有花" contra "Yuka Nagase": en otro alfabeto no se puede comparar el artista; cuentan título y duración.
                val comparable = LATIN.containsMatchIn(a) == fileArtistLatin
                val file = File(wanted, gap, fileHasArtist && comparable, rank, cover)
                score(file, a, t)?.let { Found(a, t, result.sourceId.takeIf { result.source == TrackSource.YOUTUBE }, it) }
            }
        }.maxByOrNull { it.score }
    }

    /** Lo del archivo con lo que se compara cada resultado. */
    private class File(val wanted: List<String>, val gap: Long, val hasArtist: Boolean, val rank: Int, val cover: Boolean) {
        val top: Boolean get() = rank == 0
    }

    /** Las formas limpias de un resultado: tal cual, sin paréntesis y, con " - ", cada parte con su artista. */
    private fun forms(result: RemoteTrack): List<Pair<String, String>> {
        val found = LinkedHashSet<Pair<String, String>>()
        // El artista del catálogo ya viene aparte: "japonés - romaji" no es "artista - canción".
        val by = SongNames.cleanArtist(result.artist)
        val whole = SongNames.cleanTitle(result.title)
        found += by to whole
        // "(Drop Dead) Beautiful" empieza así: no se corta.
        val short = SPACES.replace(BRACKETS.replace(whole, " "), " ").trim()
        if (short.isNotEmpty() && !whole.startsWith("(")) found += by to short
        DASH.split(whole, limit = 2).takeIf { it.size == 2 }?.forEach { part ->
            val side = BRACKETS.replace(part, " ").trim()
            if (side.isNotEmpty()) found += by to SPACES.replace(side, " ")
        }
        return found.filter { (a, t) -> a.isNotBlank() && t.isNotBlank() }
    }

    private fun score(file: File, artist: String, title: String): Float? {
        val titleWords = SongNames.words(title)
        val artistWords = SongNames.words(artist)
        // "Ed Sheeran - Shape of You" como título no: el artista va aparte.
        if (titleWords.isEmpty() || artistWords.isEmpty() || titleWords.containsAll(artistWords)) return null
        val titleHit = if (joinedIn(file.wanted, titleWords)) 1f else titleWords.count { has(file.wanted, it) }.toFloat() / titleWords.size
        val artistHit = artistHit(file.wanted, artist, artistWords)
        // "秒針を噛む" no lleva espacios: cuenta como varias palabras por su largo.
        val size = maxOf(titleWords.size, titleWords.sumOf { w -> w.count { !LATIN_CHAR.matches(it.toString()) } } / CJK_PER_WORD)
        if (rejected(file, title, artistWords, artistHit)) return null
        if (!enough(file, titleHit, artistHit, size)) return null
        // Sin artista en el archivo gana el que el buscador pone antes (el más conocido); con artista, el que dura lo mismo.
        val known = artistHit >= ARTIST
        val bonus = if (known && file.gap <= SAME_LENGTH_MS) LENGTH_BONUS else 0f
        // "What Makes A Good Man?" explica más del nombre que "A Good Man?".
        val explained = file.wanted.count { it in titleWords || it in artistWords }.toFloat() / file.wanted.size
        return titleHit + artistHit + bonus + explained * EXPLAINED - file.rank * RANK_STEP
    }

    /** Lo que nunca se acepta, aunque las palabras alcancen. */
    private fun rejected(file: File, title: String, artistWords: List<String>, artistHit: Float): Boolean {
        val words = SongNames.words(title)
        // "Stay [Radio Edit] (feat. Chris Willis)": lo de entre paréntesis no basta, el título en sí tiene que estar.
        val core = SongNames.words(BRACKETS.replace(title, " "))
        val noCore = core.isNotEmpty() && core.none { has(file.wanted, it) } && !joinedIn(file.wanted, core)
        // Sin artista que lo confirme, el título va sin errores ("Jealous" no es Jealousy, "Lemon Free" no es Lemon Tree).
        val exact = joinedIn(file.wanted, words) || words.all { it in file.wanted || (words.size > 2 && has(file.wanted, it)) }
        // Un cover solo se acepta con su propio artista, no con el original.
        val otherCover = file.cover && (artistHit < 1f || artistWords.none { it in file.wanted })
        return noCore || otherCover || (artistHit < ARTIST && !exact)
    }

    /** Qué tanto del artista está en el archivo; con varios ("A, B & C") basta uno completo. */
    private fun artistHit(wanted: List<String>, artist: String, artistWords: List<String>): Float {
        val oneWhole = ARTISTS.split(artist).map(SongNames::words).filter { it.isNotEmpty() }
            .any { words -> joinedIn(wanted, words) || words.all { hasName(wanted, it) } }
        return if (oneWhole) 1f else artistWords.count { hasName(wanted, it) }.toFloat() / artistWords.size
    }

    private fun enough(file: File, titleHit: Float, artistHit: Float, titleWords: Int): Boolean {
        val artistOk = artistHit >= ARTIST
        val sameLength = file.gap <= SAME_LENGTH_MS
        return when {
            titleHit >= TITLE && artistOk -> true

            sameLength && titleHit >= TITLE_SAME_LENGTH && artistOk -> true

            // "Kaguya-sama: Love Is War - Daddy! Daddy! Do!": el "artista" del archivo es el anime.
            file.hasArtist -> file.top && titleHit >= 1f && titleWords >= LONG_TITLE && file.gap <= ANIME_LENGTH_MS

            else -> enoughWithoutArtist(file, titleHit, titleWords)
        }
    }

    /** El archivo no dice artista: cuentan el título completo y la duración. */
    private fun enoughWithoutArtist(file: File, titleHit: Float, titleWords: Int): Boolean {
        val whole = titleHit >= 1f
        return when {
            file.rank > MAX_RANK -> false
            whole && titleWords >= MIN_TITLE_ALONE -> file.gap <= TOP_LENGTH_MS
            whole -> file.gap <= if (file.top) ONE_WORD_TOP_MS else ONE_WORD_LENGTH_MS
            else -> file.gap <= SAME_LENGTH_MS && titleHit >= TITLE && titleWords >= LONG_TITLE
        }
    }

    /** La palabra está en el nombre del archivo, tal cual o con un error de una letra (dos si es larga). */
    private fun has(wanted: List<String>, word: String): Boolean =
        word in wanted || (word.length >= MIN_FUZZY && wanted.any { near(it, word) })

    /** En un nombre de artista, los errores solo en palabras largas ("Gold" no es "Good"). */
    private fun hasName(wanted: List<String>, word: String): Boolean = word in wanted || (word.length > MIN_FUZZY && has(wanted, word))

    /** "coldplay" en "cold play", "hoshigaoyogu" en "hoshi ga oyogu": con o sin espacios dentro del archivo. */
    private fun joinedIn(wanted: List<String>, words: List<String>): Boolean {
        val joined = words.joinToString("")
        return joined.length >= MIN_FUZZY && joined in wanted.joinToString("")
    }

    private fun near(a: String, b: String): Boolean {
        val allowed = if (maxOf(a.length, b.length) >= LONG_WORD) 2 else 1
        return abs(a.length - b.length) <= allowed && a.length >= MIN_FUZZY - 1 && distance(a, b) <= allowed
    }

    /** Distancia de edición (letras que cambian, sobran o faltan). */
    private fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val change = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + change)
            }
            previous = current
        }
        return previous[b.length]
    }

    /** "Artista - Canción" o "Canción by Artista": el nombre del archivo sí dice un artista. */
    private val SPLIT = Regex("\\s[-–—]\\s|\\sby\\s", RegexOption.IGNORE_CASE)
    private val BRACKETS = Regex("\\([^)]*\\)|\\[[^]]*]")
    private val DASH = Regex("\\s+[-–—]\\s+")
    private val ARTISTS = Regex("\\s*(?:,|&|\\bx\\b|\\band\\b|\\by\\b|\\bfeat\\.?|\\bft\\.?|\\bvs\\.?)\\s*", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")
    private val LATIN = Regex("[A-Za-z]")
    private val LATIN_CHAR = Regex("[a-z0-9]")
    private val JUNK = Regex(
        "karaoke|ringtone|made popular|originally performed|in the style of|" +
            "tribute|made famous|\\b(?:top )?\\d* ?hits\\b|relaxing|kidz bop",
        RegexOption.IGNORE_CASE,
    )
    private val COVER = Regex("\\bcover\\b|spanish version|versi[oó]n en espa[nñ]ol", RegexOption.IGNORE_CASE)
    private const val RANK_STEP = 0.02f
    private const val EXPLAINED = 0.6f
    private const val MAX_RANK = 2
    private const val ONE_WORD_TOP_MS = 5_000L
    private const val CJK_PER_WORD = 2
    private const val ANIME_LENGTH_MS = 6_000L
    private const val TITLE = 0.75f
    private const val TITLE_SAME_LENGTH = 0.6f
    private const val ARTIST = 0.5f
    private const val MIN_TITLE_ALONE = 2
    private const val LONG_TITLE = 3
    private const val SAME_LENGTH_MS = 3_000L

    /** Un título de una sola palabra sin artista solo vale si dura casi exactamente lo mismo. */
    private const val ONE_WORD_LENGTH_MS = 1_500L

    /** El primer resultado con el título completo vale aunque sea otra edición (radio edit, versión del álbum). */
    private const val TOP_LENGTH_MS = 15_000L
    private const val LENGTH_BONUS = 0.5f
    private const val MIN_FUZZY = 4
    private const val LONG_WORD = 7
}
