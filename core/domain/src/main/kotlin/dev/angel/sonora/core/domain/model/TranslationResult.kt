package dev.angel.sonora.core.domain.model

/** Resultado de traducir una letra línea por línea. */
sealed interface TranslationResult {
    /** [lines]: una por cada línea pedida, en el mismo orden; null en las vacías o las que no se pudieron. */
    data class Done(val sourceLanguage: String, val lines: List<String?>) : TranslationResult

    /** La letra ya está en el idioma del teléfono. */
    data object SameLanguage : TranslationResult

    data class Failed(val reason: Reason) : TranslationResult

    enum class Reason {
        /** Sin red: el traductor es en línea. */
        OFFLINE,

        /** El traductor falló o devolvió algo que no se pudo acomodar línea por línea. */
        ERROR,
    }
}
