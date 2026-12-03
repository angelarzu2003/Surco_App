package dev.angel.sonora.core.domain.model

/** Palabra con su momento (LRC "mejorado": `<01:02.30>palabra`), para el karaoke palabra por palabra. */
data class LyricWord(val timeMs: Long, val text: String)

data class LyricLine(val timeMs: Long, val text: String, val words: List<LyricWord> = emptyList())

/** De dónde salió la letra; [key] es lo que se guarda en la base de datos. */
enum class LyricsSource(val key: String) {
    /** Etiqueta LYRICS / USLT del propio archivo. */
    EMBEDDED("embedded"),
    LRCLIB("lrclib"),
    LYRICS_PLUS("lyricsplus"),
    ;

    companion object {
        /** Las de internet, en el orden en que se prueban si no se cambia en Ajustes. */
        val ONLINE = listOf(LRCLIB, LYRICS_PLUS)

        fun fromKey(key: String): LyricsSource = entries.firstOrNull { it.key == key } ?: LRCLIB
    }
}

/** Letra de una canción: sincronizada si se puede, si no el texto plano. */
data class Lyrics(
    val synced: List<LyricLine>,
    val plain: String?,
    val instrumental: Boolean = false,
    val source: LyricsSource = LyricsSource.LRCLIB,
) {
    val isSynced: Boolean get() = synced.isNotEmpty()

    /** Índice de la línea que suena en [positionMs] (la última que ya empezó); -1 antes de la primera. */
    fun lineAt(positionMs: Long): Int {
        var low = 0
        var high = synced.lastIndex
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (synced[mid].timeMs <= positionMs) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }
}

/** Letra tal como se guarda (el LRC en texto); [found] = false recuerda que no había letra. */
data class CachedLyrics(
    val syncedLrc: String?,
    val plain: String?,
    val instrumental: Boolean,
    val found: Boolean,
    val fetchedAtMs: Long,
    val source: LyricsSource = LyricsSource.LRCLIB,
)

/**
 * Lee archivos .lrc: `[mm:ss.xx]texto`, varias marcas en una línea (`[00:10.00][01:20.00]coro`),
 * `[offset:+/-ms]` y marcas por palabra `<mm:ss.xx>`. Las etiquetas de metadatos (`[ar:…]`) se ignoran.
 */
object LrcParser {
    private val TIME_TAG = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val WORD_TAG = Regex("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>")
    private val OFFSET_TAG = Regex("\\[offset:\\s*([+-]?\\d+)]", RegexOption.IGNORE_CASE)
    private const val MS_PER_SECOND = 1000L
    private const val SECONDS_PER_MINUTE = 60L
    private const val MILLIS_DIGITS = 3

    fun parse(lrc: String): List<LyricLine> {
        // El offset positivo adelanta la letra (se resta del tiempo), como en el formato LRC.
        val offset = OFFSET_TAG.find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val lines = mutableListOf<LyricLine>()
        lrc.lineSequence().forEach { raw ->
            val tags = TIME_TAG.findAll(raw).toList()
            if (tags.isEmpty() || tags.first().range.first != 0) return@forEach
            val body = raw.substring(tags.last().range.last + 1)
            val words = parseWords(body, offset)
            val text = body.replace(WORD_TAG, "").trim()
            tags.forEach { tag -> lines += LyricLine((toMs(tag) - offset).coerceAtLeast(0), text, words) }
        }
        return lines.sortedBy { it.timeMs }
    }

    private fun parseWords(body: String, offset: Long): List<LyricWord> {
        val tags = WORD_TAG.findAll(body).toList()
        if (tags.isEmpty()) return emptyList()
        return tags.mapIndexedNotNull { index, tag ->
            val end = tags.getOrNull(index + 1)?.range?.first ?: body.length
            val word = body.substring(tag.range.last + 1, end)
            if (word.isBlank()) null else LyricWord((toMs(tag) - offset).coerceAtLeast(0), word)
        }
    }

    private fun toMs(match: MatchResult): Long {
        val (min, sec, frac) = match.destructured
        // ".5" = 500 ms, ".25" = 250 ms, ".123" = 123 ms.
        val fraction = frac.padEnd(MILLIS_DIGITS, '0').take(MILLIS_DIGITS).toLong()
        return (min.toLong() * SECONDS_PER_MINUTE + sec.toLong()) * MS_PER_SECOND + fraction
    }
}
