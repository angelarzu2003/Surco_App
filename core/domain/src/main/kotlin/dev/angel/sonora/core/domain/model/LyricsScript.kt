package dev.angel.sonora.core.domain.model

/** Qué escritura usa una letra, para saber si se puede romanizar y en qué idioma leerla. */
object LyricsScript {
    private val NOT_LATIN = Regex("(?!\\p{IsLatin})\\p{L}")
    private val KANA = Regex("[\\p{IsHiragana}\\p{IsKatakana}]")
    private val HANGUL = Regex("\\p{IsHangul}")
    private val HAN = Regex("\\p{IsHan}")
    private val CYRILLIC = Regex("\\p{IsCyrillic}")

    fun needsRomanization(text: String): Boolean = NOT_LATIN.containsMatchIn(text)

    /** Los kanjis se leen distinto en japonés y en chino: basta un kana en la canción para saber que es japonés. */
    fun languageOf(lines: List<String>): String {
        val text = lines.joinToString(" ")
        return when {
            KANA.containsMatchIn(text) -> "ja"
            HANGUL.containsMatchIn(text) -> "ko"
            HAN.containsMatchIn(text) -> "zh-CN"
            CYRILLIC.containsMatchIn(text) -> "ru"
            else -> "auto"
        }
    }
}
