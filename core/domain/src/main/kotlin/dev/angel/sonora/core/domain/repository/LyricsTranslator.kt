package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.TranslationResult

/** Traduce la letra al idioma del teléfono, línea por línea (para mostrarla debajo de cada una). */
interface LyricsTranslator {
    suspend fun translate(lines: List<String>): TranslationResult
}
