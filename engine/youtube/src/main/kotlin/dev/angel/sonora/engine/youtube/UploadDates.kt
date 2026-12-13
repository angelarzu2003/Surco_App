package dev.angel.sonora.engine.youtube

import java.util.Locale

/**
 * YouTube a veces manda la fecha de subida en inglés ("17 years ago", "Streamed 2 weeks ago") aunque se pida en
 * español; pasaba en los videos relacionados (anotado el 7/11). Con el teléfono en español se traduce; cualquier otro
 * texto o idioma queda como vino.
 */
internal object UploadDates {
    private val ENGLISH = Regex(
        "^(streamed\\s+)?(\\d+|an?|one)\\s+(second|minute|hour|day|week|month|year)s?\\s+ago$",
        RegexOption.IGNORE_CASE,
    )

    fun localize(text: String?, locale: Locale = Locale.getDefault()): String? {
        if (text == null || locale.language != SPANISH) return text
        val match = ENGLISH.matchEntire(text.trim()) ?: return text
        val (streamed, amount, unit) = match.destructured
        val count = amount.toIntOrNull() ?: 1
        val prefix = if (streamed.isBlank()) "hace" else "Transmitido hace"
        return "$prefix $count ${spanishUnit(unit.lowercase(), count)}"
    }

    private fun spanishUnit(unit: String, count: Int): String {
        val (one, many) = when (unit) {
            "second" -> "segundo" to "segundos"
            "minute" -> "minuto" to "minutos"
            "hour" -> "hora" to "horas"
            "day" -> "día" to "días"
            "week" -> "semana" to "semanas"
            "month" -> "mes" to "meses"
            else -> "año" to "años"
        }
        return if (count == 1) one else many
    }

    private const val SPANISH = "es"
}
