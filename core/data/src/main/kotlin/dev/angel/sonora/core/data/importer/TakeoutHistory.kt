package dev.angel.sonora.core.data.importer

import dev.angel.sonora.core.domain.repository.ExportedSong
import java.io.InputStream
import java.io.Reader
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Una canción que sonó en YouTube Music y cuándo ([atMs] null si la fecha no viene o no se entiende). */
internal data class HistoryPlay(val song: ExportedSong, val atMs: Long?)

/**
 * El historial de Google Takeout, en JSON o en HTML (lo que Google da si no se cambia). Trae también todo lo visto en
 * YouTube y puede pesar cientos de MB: se lee entrada por entrada y solo se guarda lo que sonó en YouTube Music, así
 * que el tamaño da igual y un archivo cortado conserva lo que sí llegó.
 */
internal object TakeoutHistory {
    private val json = Json { ignoreUnknownKeys = true }

    /** "Watched X" / "Has visto X": el historial en JSON pone un verbo delante del título. */
    private val VERBS = listOf("Watched ", "Listened to ", "Has visto ", "Viste ", "Has escuchado ", "Escuchaste ")
    private val VIDEO_PARAM = Regex("[?&]v=([A-Za-z0-9_-]{11})")
    private const val MUSIC_SITE = "music.youtube.com"
    private const val MUSIC_NAME = "YouTube Music"

    /** <a href="https://music.youtube.com/watch?v=ID">Título</a><br><a href="…/channel/…">Artista - Topic</a><br>fecha<br> */
    private val HTML_SONG = Regex("""<a href="[^"]*watch\?v(?:=|&#61;|%3D)([A-Za-z0-9_-]{11})[^"]*">(.*?)</a>""")
    private val HTML_CHANNEL = Regex("""^\s*<br\s*/?>\s*<a href="[^"]*">(.*?)</a>""")
    private val HTML_LINE = Regex("""<br\s*/?>|</div>""")
    private val HTML_ENTITY = Regex("&(#x?[0-9a-fA-F]{1,6}|[a-z]{2,6});")
    private val ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")

    fun readJson(input: InputStream): Sequence<HistoryPlay> =
        JsonRecords(input.reader()).read().filter { MUSIC_NAME in it || MUSIC_SITE in it }.mapNotNull(::fromJson)

    fun readHtml(input: InputStream): Sequence<HistoryPlay> =
        HtmlRecords(input.reader()).read().filter { MUSIC_NAME in it || MUSIC_SITE in it }.mapNotNull(::fromHtml)

    private fun fromJson(record: String): HistoryPlay? {
        val entry = runCatching { json.parseToJsonElement(record) as? JsonObject }.getOrNull() ?: return null
        val url = entry.string("titleUrl").orEmpty()
        val id = VIDEO_PARAM.find(url)?.groupValues?.get(1)
        if (id == null || (entry.string("header") != MUSIC_NAME && MUSIC_SITE !in url)) return null
        val raw = entry.string("title").orEmpty()
        val title = VERBS.firstOrNull { raw.startsWith(it) }?.let { raw.removePrefix(it) } ?: raw
        val channel = (entry["subtitles"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonObject)?.string("name") }
        val atMs = entry.string("time")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
        return HistoryPlay(song(id, title, channel), atMs)
    }

    private fun fromHtml(record: String): HistoryPlay? {
        val link = HTML_SONG.find(record) ?: return null
        // El título de la caja ("YouTube Music") o el enlace dicen que fue música; "YouTube" a secas es un video.
        if (">$MUSIC_NAME<" !in record.take(link.range.first) && MUSIC_SITE !in link.value) return null
        val (id, title) = link.destructured
        val rest = record.substring(link.range.last + 1)
        val channel = HTML_CHANNEL.find(rest)
        val afterNames = rest.substring(channel?.let { it.range.last + 1 } ?: 0)
        // La fecha es la siguiente línea con texto, antes de que acabe la caja.
        val date = afterNames.splitToSequence(HTML_LINE).map { plainText(it) }.firstOrNull { it.isNotBlank() }
        return HistoryPlay(song(id, plainText(title), channel?.groupValues?.get(1)?.let(::plainText)), date?.let(HistoryDates::parse))
    }

    private fun song(id: String, title: String, channel: String?) = ExportedSong(
        title = title.trim().ifBlank { null },
        // "Bad Bunny - Topic" (canal automático de YouTube Music) → "Bad Bunny".
        artist = channel?.removeSuffix(" - Topic")?.removeSuffix(" - Tema")?.trim(),
        youtubeId = id,
    )

    private fun JsonObject.string(key: String): String? = this[key]?.let {
        runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()
    }

    private fun plainText(html: String): String = HTML_ENTITY.replace(html) { match ->
        val name = match.groupValues[1]
        val code = when {
            name.startsWith("#x") -> name.drop(2).toIntOrNull(radix = 16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> null
        }
        code?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: ENTITIES[name] ?: match.value
    }
}

/** Lo más que mide una entrada del historial: una más larga está dañada y se salta. */
private const val MAX_RECORD = 512 * 1024
private const val CHUNK = 64 * 1024

/** Los objetos `{…}` de una lista JSON, uno por uno, sin cargar el archivo entero. */
private class JsonRecords(private val reader: Reader) {
    private val record = StringBuilder()
    private var depth = 0
    private var quoted = false
    private var escaped = false

    fun read(): Sequence<String> = sequence {
        val buffer = CharArray(CHUNK)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            for (index in 0 until count) if (endsWith(buffer[index])) yield(record.toString())
        }
    }

    /** ¿Con [char] se completó un objeto? Queda en [record] hasta que empiece el siguiente. */
    private fun endsWith(char: Char): Boolean {
        var complete = false
        if (depth == 0 && char == '{') record.clear()
        if ((depth > 0 || char == '{') && record.length <= MAX_RECORD) record.append(char)
        when {
            escaped -> escaped = false

            quoted -> readQuoted(char)

            char == '"' -> quoted = true

            char == '{' -> depth++

            char == '}' && depth > 0 -> {
                depth--
                complete = depth == 0
            }
        }
        return complete && record.length <= MAX_RECORD
    }

    private fun readQuoted(char: Char) {
        when (char) {
            '\\' -> escaped = true
            '"' -> quoted = false
        }
    }
}

/** Las cajas del historial en HTML, una por una (cada una empieza por `<div class="outer-cell`). */
private class HtmlRecords(private val reader: Reader) {
    private val pending = StringBuilder()

    fun read(): Sequence<String> = sequence {
        val buffer = CharArray(CHUNK)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            pending.append(buffer, 0, count)
            while (true) {
                val next = pending.indexOf(BOX, 1)
                if (next < 0) break
                yield(pending.substring(0, next))
                pending.delete(0, next)
            }
            // La hoja de estilos del principio: solo hace falta por si el comienzo de una caja quedó partido.
            if (pending.length > MAX_RECORD) pending.delete(0, pending.length - BOX.length)
        }
        if (pending.isNotEmpty()) yield(pending.toString())
    }

    private companion object {
        const val BOX = "<div class=\"outer-cell"
    }
}

/**
 * Las fechas del historial en HTML, escritas para leerse: "Nov 12, 2023, 10:21:43 PM CST" o "12 nov 2023, 22:21:43 CET".
 * Se entienden en español e inglés; en otro idioma la canción se importa sin su fecha.
 */
internal object HistoryDates {
    private val MONTHS = listOf(
        setOf("jan", "ene"), setOf("feb"), setOf("mar"), setOf("apr", "abr"), setOf("may"), setOf("jun"), setOf("jul"),
        setOf("aug", "ago"), setOf("sep", "set"), setOf("oct"), setOf("nov"), setOf("dec", "dic"),
    )
    private val TIME = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(?:([ap])\s?m\b)?\s*(.*)""")
    private val WORD = Regex("""\p{L}{3,}""")
    private val NUMBER = Regex("""\d+""")

    /** Las abreviaturas con su horario de verano: Java no conoce "PDT" y toma "EST" sin verano. */
    private val ZONES = mapOf(
        "EST" to "America/New_York",
        "EDT" to "America/New_York",
        "CST" to "America/Chicago",
        "CDT" to "America/Chicago",
        "MST" to "America/Denver",
        "MDT" to "America/Denver",
        "PST" to "America/Los_Angeles",
        "PDT" to "America/Los_Angeles",
        "CET" to "Europe/Madrid",
        "CEST" to "Europe/Madrid",
    )
    private const val MONTH_LETTERS = 3
    private const val FIRST_YEAR = 2005
    private const val HALF_DAY = 12

    /** [local]: la zona del teléfono, para una hora que no dice la suya o usa una abreviatura propia de su país. */
    fun parse(text: String, local: ZoneId = ZoneId.systemDefault()): Long? {
        val clean = text.replace('\u202F', ' ').replace('\u00A0', ' ').lowercase().replace(".", "")
        val time = TIME.find(clean) ?: return null
        val (hour, minute, second, half, zone) = time.destructured
        val date = clean.take(time.range.first)
        val numbers = NUMBER.findAll(date).mapNotNull { it.value.toIntOrNull() }.toList()
        val year = numbers.firstOrNull { it >= FIRST_YEAR }
        val day = numbers.firstOrNull { it < FIRST_YEAR }
        val month = WORD.findAll(date).map { word -> MONTHS.indexOfFirst { word.value.take(MONTH_LETTERS) in it } }.firstOrNull { it >= 0 }
        if (year == null || day == null || month == null) return null
        val hours = if (half.isEmpty()) hour.toInt() else hour.toInt() % HALF_DAY + if (half == "p") HALF_DAY else 0
        return try {
            LocalDateTime.of(year, month + 1, day, hours, minute.toInt(), second.toIntOrNull() ?: 0)
                .atZone(zoneOf(zone.trim().uppercase(), local)).toInstant().toEpochMilli()
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun zoneOf(name: String, local: ZoneId): ZoneId {
        val zone = TimeZone.getTimeZone(local)
        // "CST" es de México, de Estados Unidos y de China: si es como se llama la hora de aquí, es la de aquí.
        val here = setOf(zone.getDisplayName(false, TimeZone.SHORT, Locale.US), zone.getDisplayName(true, TimeZone.SHORT, Locale.US))
        if (name.isEmpty() || name in here) return local
        ZONES[name]?.let { return ZoneId.of(it) }
        // "GMT-06:00" sí lo entiende Java; lo que no conoce lo devuelve como GMT, aunque no se llame así.
        val known = TimeZone.getTimeZone(name)
        return if (known.id == "GMT" && name !in setOf("GMT", "UTC", "Z")) local else known.toZoneId()
    }
}
