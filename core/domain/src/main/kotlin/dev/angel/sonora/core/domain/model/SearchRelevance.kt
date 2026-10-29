package dev.angel.sonora.core.domain.model

import java.text.Normalizer

/**
 * Qué tan bien responde un resultado a lo que se escribió. Si buscas "lady gaga", primero va lo que es de
 * Lady Gaga y después lo que solo la menciona en el título (covers, remixes de otros usuarios).
 */
object SearchRelevance {
    private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
    private val DIACRITICS = Regex("\\p{Mn}+")

    /** Versiones de otra persona: bajan cuando el artista no es el que se buscó. */
    private val REWORK_WORDS = setOf("cover", "karaoke", "tribute", "tributo", "instrumental", "nightcore", "remix", "8d", "slowed", "sped")

    const val ARTIST_EXACT = 100
    const val ARTIST_CONTAINS = 80
    const val TITLE_EXACT = 70
    const val ALL_WORDS_IN_ARTIST = 60
    const val TITLE_CONTAINS = 40
    const val ALL_WORDS = 30
    private const val REWORK_PENALTY = 15

    fun score(query: String, title: String, artist: String): Int {
        val q = normalize(query)
        if (q.isEmpty()) return 0
        val words = q.split(' ')
        val a = normalize(artist)
        val t = normalize(title)
        val artistWords = a.split(' ').toSet()
        val base = when {
            a == q -> ARTIST_EXACT
            a.containsPhrase(q) -> ARTIST_CONTAINS
            t == q -> TITLE_EXACT
            words.all { it in artistWords } -> ALL_WORDS_IN_ARTIST
            t.containsPhrase(q) -> TITLE_CONTAINS
            words.all { word -> word in artistWords || t.split(' ').any { it.startsWith(word) } } -> ALL_WORDS
            else -> 0
        }
        val rework = base < ARTIST_CONTAINS && t.split(' ').any { it in REWORK_WORDS }
        return if (rework) (base - REWORK_PENALTY).coerceAtLeast(0) else base
    }

    /** Ordena de más a menos relevante; los empates conservan el orden del catálogo. */
    fun <T> rank(items: List<T>, query: String, title: (T) -> String, artist: (T) -> String): List<T> =
        items.sortedByDescending { score(query, title(it), artist(it)) }

    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .lowercase()
        .replace(NON_ALPHANUMERIC, " ")
        .trim()

    /** La frase completa como palabras enteras: "lady gaga" está en "lady gaga bruno mars", no en "ladygagafan". */
    private fun String.containsPhrase(phrase: String): Boolean = " $this ".contains(" $phrase ")
}
