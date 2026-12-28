package dev.angel.sonora.engine.streaming.artwork

import kotlin.math.abs
import kotlin.math.min

/** Un resultado de un catálogo: su nombre, su duración (0 si no se sabe), su portada y qué tan escuchada es (0 = no se sabe). */
internal data class SongCandidate(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUrl: String,
    val popularity: Long = 0,
    /** El género que da el catálogo (iTunes: "Latin", "Música Mexicana"); null si no lo da. */
    val genre: String? = null,
    /** Un video de YouTube Music: dice qué canción es, pero su imagen es un cuadro del video, no una portada. */
    val fromVideo: Boolean = false,
)

/**
 * Confirma que un resultado es la canción del archivo. El título del resultado (sin lo que va entre paréntesis)
 * tiene que estar completo en el nombre del archivo, palabra por palabra, perdonando una o dos letras ("Deat" es
 * "Death") y palabras pegadas, y sin contar las palabras que ya usó el artista (en "いのちの食べ方 - Eve" la canción
 * "Eve" de Eve no es). Además:
 * - si también está el artista, basta con que la duración no sea muy distinta (un video trae intro o final de más):
 *   coincidencia segura;
 * - sin el artista, pero con el nombre de quien hizo el remix, también es segura: del mismo remix suele haber una corta y una
 *   larga, así que la duración puede ser otra;
 * - sin ninguno de los dos, el título tiene que explicar casi todo el nombre y la duración parecerse: coincidencia débil
 *   ([Verdict.exact] si es casi idéntica); quien busca decide si es la única posible. Un título de puros números no vale:
 *   en "Pista 01" es el número de la pista, no la canción "01" de alguien.
 * Los resultados con el mismo título que no cumplen lo demás vuelven con [Verdict.accepted] en false: sirven para saber
 * si hay otros artistas con esa canción.
 * Una versión distinta (remix, en vivo, karaoke, cover…) solo vale si el nombre del archivo también la menciona.
 */
internal object SongMatcher {

    /**
     * [accepted]: es la canción. [score]: más es mejor. [artistConfirmed]: el nombre del archivo también dice el
     * artista (o quién hizo el remix). [exact]: la duración coincide casi al segundo.
     */
    data class Verdict(val accepted: Boolean, val score: Double, val artistConfirmed: Boolean, val exact: Boolean)

    /** Qué tan bien coincide el resultado, o null si ni siquiera el título coincide. */
    @Suppress("CyclomaticComplexMethod")
    fun judge(name: SongNameParser.Parsed, durationMs: Long, candidate: SongCandidate): Verdict? {
        if (candidate.artworkUrl.isBlank()) return null
        val words = name.words
        val mainTitle = SongNameParser.words(candidate.title.replace(EXTRAS, " "))
        if (mainTitle.isEmpty() || mainTitle.all(SongNameParser::isNoise)) return null
        val extras = SongNameParser.words(EXTRAS.findAll(candidate.title).joinToString(" ") { it.value }.replace(SAME_VERSION, " "))
        val otherVersion = (extras + SongNameParser.words("${candidate.artist} ${candidate.album}"))
            .any { it in VERSION_WORDS && !contains(words, it) }
        if (otherVersion) return null

        val (artistCoverage, artistWords) = candidate.artist.split(ARTIST_SEPARATORS)
            .map { SongNameParser.words(it) }
            .map { coverage(it, words) to it }
            .maxByOrNull { it.first } ?: (0.0 to emptyList())
        val remixer = remixerOf(candidate.title)
        val sameRemix = remixer.isNotEmpty() && remixer.all { contains(words, it) }
        val names = if (artistCoverage >= HALF) artistWords else remixer.takeIf { sameRemix }.orEmpty()
        val titleCoverage = coverage(mainTitle, without(words, names))
        val explained = SongNameParser.words("${candidate.title} ${candidate.artist} ${candidate.album}")
        val queryCoverage = coverage(name.meaningful, explained)
        val delta = if (durationMs > 0 && candidate.durationMs > 0) abs(durationMs - candidate.durationMs) else null
        val videoLonger = delta != null && durationMs > candidate.durationMs

        if (titleCoverage < 1.0) return null
        val artistConfirmed = artistCoverage >= HALF || sameRemix
        val accepted = when {
            sameRemix -> delta == null || delta <= REMIX_MS
            artistConfirmed -> delta == null || delta <= CLOSE_MS || (videoLonger && delta <= VIDEO_EXTRA_MS)
            mainTitle.none { it.any(Char::isLetter) } -> false
            else -> delta != null && delta <= AMBIGUOUS_MS && queryCoverage >= MOSTLY
        }
        val durationScore = when {
            delta == null -> 0.0
            delta <= EXACT_MS -> 1.0
            delta <= CLOSE_MS -> HALF
            else -> 0.0
        }
        val score = titleCoverage * TITLE_WEIGHT + artistCoverage * ARTIST_WEIGHT + queryCoverage + durationScore
        return Verdict(accepted, score, artistConfirmed, exact = delta != null && delta <= EXACT_MS)
    }

    /** Quién hizo el remix: "Where Them Girls At (Nicky Romero Remix)" → nicky, romero. Vacío si no es un remix o no lo dice. */
    private fun remixerOf(title: String): List<String> = REMIX.find(title)?.let { SongNameParser.words(it.groupValues[1]) }.orEmpty()
        .filter { it.length > 1 && !it.all(Char::isDigit) && it !in VERSION_WORDS && it !in PLAIN_REMIX }

    /** [words] sin las palabras del artista (cada una una sola vez: "Eve - Eve" sigue teniendo título). */
    private fun without(words: List<String>, artistWords: List<String>): List<String> {
        val remaining = words.toMutableList()
        artistWords.forEach { wanted -> remaining.indexOfFirst { similar(it, wanted) }.takeIf { it >= 0 }?.let(remaining::removeAt) }
        return remaining
    }

    /** Fracción de [needed] que aparece en [words]; las letras sueltas ("a", "x") no cuentan. */
    private fun coverage(needed: List<String>, words: List<String>): Double {
        val counted = needed.filter { it.length > 1 || it.first().isDigit() || isCjk(it) }
        if (counted.isEmpty()) return 0.0
        return counted.count { contains(words, it) }.toDouble() / counted.size
    }

    private fun contains(words: List<String>, word: String): Boolean = words.any { similar(it, word) }

    /**
     * ¿La palabra [found] (del texto donde se busca) es [wanted]? Igual, con una o dos letras de diferencia, o con
     * algo pegado al final ("bachelorette" no, pero "shadowsx" sí contiene "shadows").
     */
    fun similar(found: String, wanted: String): Boolean {
        if (found == wanted) return true
        if (found.any(Char::isDigit) || wanted.any(Char::isDigit)) return false
        if (isCjk(found) || isCjk(wanted)) {
            return min(found.length, wanted.length) >= 2 && (found.contains(wanted) || wanted.contains(found))
        }
        val shorter = min(found.length, wanted.length)
        if (shorter < MIN_FUZZY) return false
        if (found.length - wanted.length <= MAX_GLUED && found.startsWith(wanted)) return true
        val (a, b) = found to wanted
        val allowed = if (shorter >= LONG_WORD) 2 else 1
        return abs(a.length - b.length) <= allowed && distance(a, b) <= allowed
    }

    private fun isCjk(word: String): Boolean = word.any { Character.UnicodeScript.of(it.code) in CJK_SCRIPTS }

    /** Distancia de Levenshtein (palabras cortas: basta con dos filas). */
    private fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val current = IntArray(b.length + 1)
            current[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                current[j + 1] = minOf(current[j] + 1, previous[j + 1] + 1, previous[j] + cost)
            }
            previous = current
        }
        return previous[b.length]
    }

    private const val HALF = 0.5
    private const val MOSTLY = 0.6
    private const val TITLE_WEIGHT = 3.0
    private const val ARTIST_WEIGHT = 2.0
    private const val EXACT_MS = 3_000L
    private const val AMBIGUOUS_MS = 8_000L
    private const val CLOSE_MS = 15_000L
    private const val VIDEO_EXTRA_MS = 60_000L
    private const val REMIX_MS = 180_000L
    private const val MIN_FUZZY = 4
    private const val LONG_WORD = 8
    private const val MAX_GLUED = 3

    /** Lo que va entre paréntesis o después de " - " en el título de un catálogo: "(Remix)", " - Remastered 2011". */
    private val EXTRAS = Regex("\\s*[(\\[][^)\\]]*[)\\]]|\\s+-\\s+.*$")

    /** El remix y lo que va antes de esa palabra: "(Nicky Romero Remix)", "[Outlines Extended Remix]". */
    private val REMIX = Regex("[(\\[]([^()\\[\\]]*?)\\s*\\bremix\\b[^()\\[\\]]*[)\\]]", RegexOption.IGNORE_CASE)

    /** "(Club Remix)" no dice de quién es. */
    private val PLAIN_REMIX = setOf("the", "official", "oficial", "original", "club", "radio", "house", "dance", "dj", "new", "short")

    /** Esto en los paréntesis sigue siendo la misma grabación. */
    private val SAME_VERSION = Regex(
        "original mix|album version|radio edit|remaster(ed)?( \\d{4})?|\\d{4} remaster(ed)?|single version",
        RegexOption.IGNORE_CASE,
    )

    private val VERSION_WORDS = setOf(
        "remix", "mix", "live", "vivo", "directo", "instrumental", "karaoke", "cover", "acoustic", "acustico", "piano",
        "extended", "sped", "slowed", "reverb", "nightcore", "demo", "tribute", "backingtrack", "lullaby", "rerecorded",
        "edit", "version", "orchestral", "orchestra", "8bit", "rockaraoke", "espanol", "spanish", "tributo", "originally",
        "performed", "style", "made", "famous",
    )

    private val ARTIST_SEPARATORS = Regex("\\s*(?:,|&|/|\\bx\\b|\\bfeat\\.?|\\bft\\.?|\\band\\b|\\by\\b)\\s*", RegexOption.IGNORE_CASE)

    private val CJK_SCRIPTS = setOf(
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
    )
}
