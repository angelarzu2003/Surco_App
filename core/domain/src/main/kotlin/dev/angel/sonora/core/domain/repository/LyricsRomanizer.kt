package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.TranslationResult

/** Escribe en letras latinas cómo suena la letra (japonés, coreano, chino, ruso…), línea por línea. */
interface LyricsRomanizer {
    /** [TranslationResult.SameLanguage]: todo está ya en letras latinas. */
    suspend fun romanize(lines: List<String>): TranslationResult
}
