package dev.angel.sonora.core.domain.model

import java.text.Normalizer

/**
 * Qué tan bien responde un resultado a lo que se escribió. Si buscas "lady gaga", primero va lo que es de
 * Lady Gaga y después lo que solo la menciona en el título (covers, remixes de otros usuarios).
 */
object SearchRelevance {
    private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
    private val DIACRITICS = Regex("\\p{Mn}+")
    private val TITLE_DASH = Regex("\\s[-–—]\\s")

    /** Lo que separa a los artistas de una colaboración: "Lady Gaga, Bruno Mars", "A & B", "A feat. B". */
    private val ARTIST_SEPARATORS = Regex("\\s*(?:[,&/+]|\\bfeat\\.?|\\bft\\.?|\\bx\\b|\\bwith\\b)\\s*", RegexOption.IGNORE_CASE)

    /** Versiones de otra persona: bajan cuando el artista no es el que se buscó. */
    private val REWORK_WORDS = setOf(
        "cover", "karaoke", "tribute", "tributo", "instrumental", "nightcore", "remix", "8d", "slowed", "sped", "parody", "parodia",
    )

    const val ARTIST_EXACT = 100

    /** "daft punk get lucky": una parte es el artista y el resto está en el título. Es la canción que se buscaba. */
    const val ARTIST_AND_TITLE = 90
    const val ARTIST_CONTAINS = 80
    const val TITLE_EXACT = 70
    const val ALL_WORDS_IN_ARTIST = 60
    const val TITLE_CONTAINS = 40
    const val ALL_WORDS = 30
    private const val REWORK_PENALTY = 15
    private const val KARAOKE = "karaoke"
    private const val COVER_PENALTY = 25
    private val WANTS_COVER = setOf(KARAOKE, "instrumental", "cover")
    private val COVER_PHRASE = Regex(
        // "perf\\w*": hay karaokes que escriben "Perfomed".
        "\\b(originally perf\\w* by|made popular by|as popularized by|popularized by|in the style of|karaoke version|" +
            "instrumental version|tribute to)\\b",
    )

    fun score(query: String, title: String, artist: String): Int {
        val q = normalize(query)
        if (q.isEmpty()) return 0
        val words = q.split(' ')
        val a = normalize(artist)
        val t = normalize(title)
        val artistWords = a.split(' ').toSet()
        val base = when {
            a == q -> ARTIST_EXACT
            artistPlusTitle(words, artistNames(artist), t) -> ARTIST_AND_TITLE
            a.containsPhrase(q) -> ARTIST_CONTAINS
            sameTitle(title, q) -> TITLE_EXACT
            words.all { it in artistWords } -> ALL_WORDS_IN_ARTIST
            t.containsPhrase(q) -> TITLE_CONTAINS
            words.all { word -> word in artistWords || t.split(' ').any { it.startsWith(word) } } -> ALL_WORDS
            else -> 0
        }
        val rework = if (isRework(base, t, artistWords, words)) REWORK_PENALTY else 0
        return (base - rework - coverPenalty(t, words)).coerceAtLeast(0)
    }

    /**
     * Las pistas de karaoke se anuncian como tales ("Originally Performed By The Weeknd", "Made Popular By…", "Karaoke
     * Version"): bajan más que un remix, que también puede ser la original ("Save Your Tears (Remix)" con Ariana Grande
     * empataba con los karaokes y salían arriba, 28/11). Salvo que se busque karaoke o instrumental.
     */
    private fun coverPenalty(title: String, words: List<String>): Int =
        if (COVER_PHRASE.containsMatchIn(title) && words.none { it in WANTS_COVER }) COVER_PENALTY else 0

    /** Versión de otra persona; también un canal de karaoke ("ZZang KARAOKE"), salvo que se busque karaoke. */
    private fun isRework(base: Int, title: String, artistWords: Set<String>, words: List<String>): Boolean =
        (base < ARTIST_CONTAINS && title.split(' ').any { it in REWORK_WORDS }) || (KARAOKE in artistWords && KARAOKE !in words)

    /**
     * Las canciones de todos los catálogos en una sola lista, de más a menos relevante. En un empate va primero YouTube
     * (ahí están las originales) y luego el orden de cada catálogo. Antes se mostraba un catálogo detrás del otro y con
     * "die with a smile" salían primero covers de Audius con el título exacto; la de Lady Gaga quedaba 11.ª (28/11).
     */
    fun merge(query: String, bySource: Map<TrackSource, List<RemoteTrack>>): List<RemoteTrack> = bySource.entries
        .flatMap { (source, tracks) -> tracks.mapIndexed { index, track -> Triple(source, index, track) } }
        .sortedWith(
            compareByDescending<Triple<TrackSource, Int, RemoteTrack>> { score(query, it.third.title, it.third.artist) }
                .thenBy { if (it.first == TrackSource.YOUTUBE) 0 else 1 }
                .thenBy { it.second },
        )
        .map { it.third }

    /**
     * Cuando lo buscado es una canción concreta, solo esa y lo de su artista (no canciones parecidas de otros):
     * - "artista + título" ("daft punk get lucky"): la canción de ese artista y después otras suyas; lo demás se quita.
     * - Solo el título exacto ("get lucky"): la primera con ese título (en YouTube Music, la original y la más
     *   escuchada), lo de su mismo artista y, al final, otras canciones que se llaman igual (por si era otra); las
     *   parecidas que no se llaman así se quitan.
     * - Lo demás (un artista, palabras sueltas) queda igual.
     * [items] ya viene ordenado de más a menos relevante ([merge]).
     */
    fun <T> focus(query: String, items: List<T>, title: (T) -> String, artist: (T) -> String): List<T> {
        val q = normalize(query)
        val words = q.split(' ')
        if (q.isEmpty() || items.isEmpty()) return items
        fun names(item: T) = artistNames(artist(item))
        fun sameArtist(item: T, main: Set<String>) = names(item).any { it in main }
        val song = items.firstOrNull { artistPlusTitle(words, names(it), normalize(title(it))) && !isCover(it, title, words) }
        if (song != null) {
            val main = names(song)
            val versions = items.filter { sameArtist(it, main) && artistPlusTitle(words, names(it), normalize(title(it))) }
            // Primero lo del artista principal y después lo de quien colabora ("feat."), cada grupo en su orden.
            val primary = artist(song).split(ARTIST_SEPARATORS).map(::normalize).firstOrNull()
            val more = items.filter { sameArtist(it, main) && it !in versions }.sortedBy { if (primary in names(it)) 0 else 1 }
            return versions + more
        }
        val first = items.first()
        if (!sameTitle(title(first), q) || normalize(artist(first)) == q) return items
        val main = names(first)
        val mine = items.filter { sameArtist(it, main) }
        return mine + items.filter { it !in mine && sameTitle(title(it), q) }
    }

    private fun <T> isCover(item: T, title: (T) -> String, words: List<String>): Boolean = coverPenalty(normalize(title(item)), words) > 0

    /** Ordena de más a menos relevante; los empates conservan el orden del catálogo. */
    fun <T> rank(items: List<T>, query: String, title: (T) -> String, artist: (T) -> String): List<T> =
        items.sortedByDescending { score(query, title(it), artist(it)) }

    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .lowercase()
        .replace(NON_ALPHANUMERIC, " ")
        .trim()

    /**
     * Lo buscado se parte en dos (artista + título o título + artista): el trozo del artista es el nombre completo de uno
     * de los artistas y cada palabra del otro trozo está en el título (la última puede estar a medio escribir). Así "daft
     * punk get lucky" da con "Get Lucky" de Daft Punk y no con una parodia titulada "Daft Punk - Get Lucky" de otro
     * canal, y "lady gaga" no premia una canción "Gaga" de "Lady Bird".
     */
    private fun artistPlusTitle(words: List<String>, names: Set<String>, title: String): Boolean {
        if (words.size < 2 || names.isEmpty() || title.isEmpty()) return false
        val titleWords = title.split(' ')
        fun inTitle(part: List<String>, lastMayBePartial: Boolean) = part.withIndex().all { (index, word) ->
            word in titleWords || (lastMayBePartial && index == part.lastIndex && titleWords.any { it.startsWith(word) })
        }
        return (1 until words.size).any { cut ->
            val first = words.subList(0, cut)
            val rest = words.subList(cut, words.size)
            (first.joinToString(" ") in names && inTitle(rest, lastMayBePartial = true)) ||
                (rest.joinToString(" ") in names && inTitle(first, lastMayBePartial = false))
        }
    }

    /**
     * El título es lo buscado ([query] ya normalizado), entero o una de las mitades de un título en dos escrituras: las
     * canciones japonesas de YouTube Music se llaman "ブルーチーズ - Blue Cheese", y con "blue cheese" debe contar como
     * título exacto. "Lady Gaga, Bruno Mars - Die With A Smile" (las dos en letras latinas) es artista y título: no.
     */
    private fun sameTitle(title: String, query: String): Boolean {
        if (normalize(title) == query) return true
        val parts = title.split(TITLE_DASH)
        return parts.size == 2 && parts.count(::hasOtherScript) == 1 && parts.any { normalize(it) == query }
    }

    /** Tiene letras que no son latinas (japonés, coreano, cirílico…). */
    private fun hasOtherScript(text: String): Boolean =
        text.any { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }

    /** Cada artista de una colaboración por separado, normalizado. */
    private fun artistNames(artist: String): Set<String> =
        artist.split(ARTIST_SEPARATORS).map(::normalize).filter { it.isNotEmpty() }.toSet()

    /** La frase completa como palabras enteras: "lady gaga" está en "lady gaga bruno mars", no en "ladygagafan". */
    private fun String.containsPhrase(phrase: String): Boolean = " $this ".contains(" $phrase ")
}
