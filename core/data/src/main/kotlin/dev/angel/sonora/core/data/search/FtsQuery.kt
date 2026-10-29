package dev.angel.sonora.core.data.search

import java.text.Normalizer

/**
 * Convierte lo que escribe el usuario en una expresión FTS segura: solo letras y números,
 * cada palabra como prefijo. "luz de neón" → `luz* de* neón*`.
 * Así ningún carácter especial de FTS (comillas, NEAR, -, *) llega a la consulta.
 */
object FtsQuery {
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private val marks = Regex("\\p{Mn}+")

    fun tokens(input: String): List<String> = input.lowercase().split(separators).filter { it.isNotBlank() }

    fun build(input: String): String? {
        val tokens = tokens(input)
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { "$it*" }
    }

    /** Minúsculas y sin acentos, para comparar nombres de álbum o artista con la búsqueda. */
    fun normalize(text: String): String = marks.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), "")

    /** ¿Cada palabra buscada es el inicio de alguna palabra de [text]? */
    fun matchesAllPrefixes(text: String, tokens: List<String>): Boolean {
        val words = normalize(text).split(separators)
        return tokens.all { token ->
            val t = normalize(token)
            words.any { it.startsWith(t) }
        }
    }

    /** Patrón LIKE con comodines escapados (se usa con ESCAPE '\'). */
    fun likePattern(input: String): String {
        val escaped = input.trim()
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        return "%$escaped%"
    }
}
