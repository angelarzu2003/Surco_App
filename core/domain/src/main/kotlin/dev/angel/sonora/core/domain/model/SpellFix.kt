package dev.angel.sonora.core.domain.model

import kotlin.math.abs
import kotlin.math.min

/** Cómo está escrita una búsqueda. */
sealed interface Spelling {
    /** Hay nombres que se escriben así. */
    data object Right : Spelling

    /** No se sabe (sin internet, o nadie sugirió nada). */
    data object Unknown : Spelling

    /** Parece un error: lo que se quiso escribir es [text]. */
    data class Fixed(val text: String) : Spelling
}

/**
 * Perdona errores al escribir: "shakria" es "shakira" y "vad buny", "bad bunny". Una palabra se parece a otra si cambian una
 * o dos letras (según lo larga que sea), si dos están al revés o si suenan igual en español (b/v, s/c/z, h, ll/y, qu/k, letras
 * dobles).
 */
object SpellFix {

    /**
     * Compara lo escrito con lo que sugiere YouTube Music, que ya viene bien escrito. Si alguna sugerencia empieza justo así,
     * está bien (o a medio escribir) y no se toca.
     */
    fun fromSuggestions(query: String, suggestions: List<String>): Spelling {
        val typed = words(query)
        val names = suggestions.map(::words).filter { it.isNotEmpty() }
        if (typed.isEmpty() || names.isEmpty()) return Spelling.Unknown
        val text = typed.joinToString(" ")
        if (names.any { it.joinToString(" ").startsWith(text) }) return Spelling.Right
        return names.take(TRUSTED).firstNotNullOfOrNull { closest(typed, it) }?.let { Spelling.Fixed(it) } ?: Spelling.Unknown
    }

    /** Las primeras palabras de [name], si son lo escrito con algún error; null si es otra cosa. */
    private fun closest(typed: List<String>, name: List<String>): String? {
        // Pegado o separado de más: "coldplay" y "cold play", "badbunny" y "bad bunny".
        val glued = sound(typed.joinToString(""))
        val sameSound = (1..name.size).firstOrNull { sound(name.take(it).joinToString("")) == glued }
        if (sameSound != null) return name.take(sameSound).joinToString(" ")
        val fixed = typed.mapIndexedNotNull { index, word ->
            val meant = name.getOrNull(index)
            // La última puede ir a medio escribir: esa se queda como va.
            if (index == typed.lastIndex && meant?.startsWith(word) == true) word else meant?.takeIf { errors(word, it, short = 1) != null }
        }
        return fixed.takeIf { it.size == typed.size }?.joinToString(" ")
    }

    /**
     * Cambia cada palabra de [query] que no esté en [vocabulary] (las palabras de tu música, con cuántas veces sale cada una)
     * por la que más se parece. null si no hay nada que cambiar o alguna no se parece a ninguna. [strict]: solo si suena igual
     * o es una palabra larga con un error, para cuando lo escrito existe pero no lo tienes ("Corea" no es "Correa").
     */
    fun fromWords(query: String, vocabulary: Map<String, Int>, strict: Boolean = false): String? {
        val typed = words(query)
        val fixed = typed.map { word ->
            if (vocabulary.keys.any { it.startsWith(word) }) word else mostSimilar(word, vocabulary, strict) ?: return null
        }
        return fixed.joinToString(" ").takeIf { fixed != typed }
    }

    private fun mostSimilar(word: String, vocabulary: Map<String, Int>, strict: Boolean): String? = vocabulary.entries
        // Con los mismos errores gana la palabra que más se repite en tu música.
        .mapNotNull { (name, times) -> mistakes(word, name, strict)?.let { Triple(name, it, times) } }
        .minWithOrNull(compareBy<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third })
        ?.first

    /** Los errores entre [word] y [name] (o su principio, si se va a medio escribir); null si no se parecen lo suficiente. */
    private fun mistakes(word: String, name: String, strict: Boolean): Int? {
        val whole = errors(word, name, short = 0)
        if (strict) return whole?.takeIf { it == 0 || (it == 1 && word.length >= STRICT_LENGTH) }
        // "shakr" ya se parece al principio de "shakira".
        val start = if (word.length in MIN_START until name.length) errors(word, name.take(word.length), short = 0) else null
        return listOfNotNull(whole, start?.plus(1)).minOrNull()
    }

    /** Cuántos errores separan [typed] de [name]; 0 si suenan igual y null si son palabras distintas. */
    private fun errors(typed: String, name: String, short: Int): Int? {
        if (typed == name) return 0
        // "1989" y "1999" no son la misma palabra mal escrita, y en japonés una letra es otra palabra.
        if (!typed.all(::isAlphabetic) || !name.all(::isAlphabetic)) return null
        val allowed = when {
            typed.length < MIN_LENGTH -> 0
            typed.length == MIN_LENGTH -> short
            typed.length < LONG_WORD -> 1
            else -> 2
        }
        val heard = sound(typed)
        val meant = sound(name)
        if (heard == meant) return 0
        return min(distance(typed, name, allowed), distance(heard, meant, allowed)).takeIf { it <= allowed }
    }

    private fun isAlphabetic(char: Char): Boolean = when (Character.UnicodeScript.of(char.code)) {
        Character.UnicodeScript.LATIN, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK -> char.isLetter()
        else -> false
    }

    /** Cómo suena en español, a grandes rasgos. */
    private fun sound(word: String): String = SOUNDS.fold(word) { text, (from, to) -> text.replace(from, to) }

    private val SOUNDS = listOf(
        Regex("sh") to "ch",
        Regex("ph") to "f",
        Regex("(?<!c)h") to "",
        Regex("qu(?=[ei])|q|c(?=[^eih]|$)|ck") to "k",
        Regex("k+") to "k",
        Regex("c(?=[ei])|z") to "s",
        Regex("v") to "b",
        Regex("ll") to "y",
        Regex("g(?=[ei])") to "j",
        // Letras dobles ("metalica"), menos la rr, que sí suena distinta: "corea" no es "correa".
        Regex("([^r])\\1+") to "$1",
    )

    /** Letras de más, de menos, cambiadas o dos seguidas al revés. Deja de contar al pasar de [limit]. */
    private fun distance(a: String, b: String, limit: Int): Int {
        if (abs(a.length - b.length) > limit) return limit + 1
        var beforeLast = IntArray(b.length + 1)
        var last = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                val swapped = if (isSwapped(a, i, b, j)) beforeLast[j - 2] + 1 else Int.MAX_VALUE
                current[j] = minOf(current[j - 1] + 1, last[j] + 1, minOf(last[j - 1] + cost, swapped))
            }
            if (current.min() > limit) return limit + 1
            beforeLast = last
            last = current
        }
        return last[b.length]
    }

    /** Las dos letras que terminan en [i] y [j] son las mismas, al revés. */
    private fun isSwapped(a: String, i: Int, b: String, j: Int): Boolean =
        i > 1 && j > 1 && a.substring(i - 2, i) == b.substring(j - 2, j).reversed()

    /** Las palabras de un texto, en minúsculas y sin acentos. */
    fun words(text: String): List<String> = SearchRelevance.normalize(text).split(' ').filter { it.isNotEmpty() }

    /** Las primeras sugerencias son las que corrigen; las demás ya se van a otra cosa. */
    private const val TRUSTED = 3
    private const val MIN_LENGTH = 3
    private const val LONG_WORD = 7
    private const val STRICT_LENGTH = 6
    private const val MIN_START = 5
}
