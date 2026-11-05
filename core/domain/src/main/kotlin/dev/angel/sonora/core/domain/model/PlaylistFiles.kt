package dev.angel.sonora.core.domain.model

import java.text.Normalizer
import kotlin.math.abs

/** Formatos para pasar listas entre apps (plan: "Importar/exportar M3U y CSV"). */
enum class PlaylistFormat(val extension: String, val mimeType: String) {
    M3U("m3u8", "audio/x-mpegurl"),
    CSV("csv", "text/csv"),
}

/** Una fila de un archivo de lista: lo que haga falta para encontrar la canción en este teléfono. */
data class PlaylistFileEntry(val title: String, val artist: String, val durationMs: Long? = null, val location: String? = null)

data class ParsedPlaylist(val name: String?, val entries: List<PlaylistFileEntry>)

/** Resultado de importar: la lista creada y cuántas de sus canciones se encontraron. */
data class PlaylistImportResult(val playlistId: PlaylistId, val name: String, val matched: Int, val total: Int)

/**
 * Lectura y escritura de listas en M3U (con `#EXTINF`, como la mayoría de reproductores) y CSV (incluye las columnas
 * de Exportify para Spotify). Al importar, cada fila se busca en la biblioteca por ubicación, luego por título y
 * artista (sin acentos ni mayúsculas), y por último solo por título si la duración coincide (±3 s).
 */
object PlaylistFiles {

    fun export(name: String, tracks: List<Track>, format: PlaylistFormat): String = when (format) {
        PlaylistFormat.M3U -> buildString {
            appendLine("#EXTM3U")
            appendLine("#PLAYLIST:${name.oneLine()}")
            tracks.forEach { track ->
                val seconds = if (track.durationMs > 0) track.durationMs / MS_PER_SECOND else -1
                appendLine("#EXTINF:$seconds,${track.artist.oneLine()} - ${track.title.oneLine()}")
                appendLine(track.uri)
            }
        }

        PlaylistFormat.CSV -> buildString {
            appendLine(CSV_HEADER.joinToString(","))
            tracks.forEach { track ->
                appendLine(
                    listOf(
                        track.title,
                        track.artist,
                        track.album,
                        track.durationMs.toString(),
                        track.uri,
                    ).joinToString(",", transform = ::csvField),
                )
            }
        }
    }

    /** Detecta el formato por el contenido (o la extensión) y lee las filas; las que no tienen título se saltan. */
    fun parse(text: String, fileName: String?): ParsedPlaylist {
        val clean = text.removePrefix(BOM)
        val baseName = fileName?.substringAfterLast('/')?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
        val isM3u =
            clean.trimStart().startsWith("#EXTM3U") || fileName.orEmpty().lowercase().let { it.endsWith(".m3u") || it.endsWith(".m3u8") }
        return if (isM3u) parseM3u(clean, baseName) else parseCsv(clean, baseName)
    }

    /** Una canción de la biblioteca por fila (null si no se encontró), en el mismo orden. */
    fun match(entries: List<PlaylistFileEntry>, library: List<Track>): List<Track?> {
        val byLocation = library.associateBy { it.uri }
        val byTitleArtist = library.groupBy { key(it.title) + "|" + key(it.artist) }
        val byTitle = library.groupBy { key(it.title) }
        return entries.map { entry ->
            entry.location?.let(byLocation::get)
                ?: byTitleArtist[key(entry.title) + "|" + key(entry.artist)]?.closestTo(entry.durationMs)
                ?: byTitle[key(entry.title)]?.filter {
                    entry.durationMs != null &&
                        abs(it.durationMs - entry.durationMs) <= DURATION_TOLERANCE_MS
                }
                    ?.singleOrNull()
        }
    }

    private fun parseM3u(text: String, fallbackName: String?): ParsedPlaylist {
        var name = fallbackName
        var pending: PlaylistFileEntry? = null
        val entries = mutableListOf<PlaylistFileEntry>()
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            when {
                line.startsWith("#PLAYLIST:") -> name = line.substringAfter(':').trim().ifBlank { name }

                line.startsWith("#EXTINF:") -> pending = extinf(line)

                line.startsWith("#") -> Unit

                else -> {
                    entries += pending?.copy(location = line) ?: fromFileName(line)
                    pending = null
                }
            }
        }
        return ParsedPlaylist(name, entries.filter { it.title.isNotBlank() })
    }

    /** `#EXTINF:215,Faros - Luz de neón` (la duración en segundos; -1 si no se sabe). */
    private fun extinf(line: String): PlaylistFileEntry {
        val body = line.removePrefix("#EXTINF:")
        val seconds = body.substringBefore(',').trim().substringBefore(' ').toLongOrNull()?.takeIf { it > 0 }
        val (artist, title) = splitArtistTitle(body.substringAfter(',', ""))
        return PlaylistFileEntry(title, artist, seconds?.times(MS_PER_SECOND))
    }

    /** Sin `#EXTINF`: el nombre del archivo ("Faros - Luz de neón.flac") es lo único que hay. */
    private fun fromFileName(location: String): PlaylistFileEntry {
        val file = location.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        val (artist, title) = splitArtistTitle(decodeFileName(file))
        return PlaylistFileEntry(title, artist, location = location)
    }

    /**
     * "Luz%20de%20ne%C3%B3n" → "Luz de neón". Con el nombre de la codificación (la versión con `Charset` solo existe
     * desde Android 13 y en los anteriores cerraba la app). Un `%` suelto ("100% Love") no es un escape: queda tal cual.
     */
    private fun decodeFileName(file: String): String = try {
        java.net.URLDecoder.decode(file.replace("+", "%2B"), "UTF-8")
    } catch (_: IllegalArgumentException) {
        file
    }

    private fun splitArtistTitle(text: String): Pair<String, String> {
        val separator = text.indexOf(ARTIST_SEPARATOR)
        return if (separator < 0) {
            "" to text.trim()
        } else {
            text.substring(0, separator).trim() to text.substring(separator + ARTIST_SEPARATOR.length).trim()
        }
    }

    private fun parseCsv(text: String, fallbackName: String?): ParsedPlaylist {
        val rows = CsvReader(text).rows()
        val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return ParsedPlaylist(fallbackName, emptyList())
        fun column(vararg names: String) = header.indexOfFirst { it in names }.takeIf { it >= 0 }
        val title = column("title", "título", "titulo", "track name", "name", "song") ?: return ParsedPlaylist(fallbackName, emptyList())
        val artist = column("artist", "artista", "artist name(s)", "artist name", "artists")
        val duration = column("duration_ms", "duration (ms)", "duración (ms)", "duration")
        val location = column("uri", "location", "path", "ubicación", "file")
        val entries = rows.drop(1).mapNotNull { row ->
            val name = row.getOrNull(title)?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            PlaylistFileEntry(
                title = name,
                // Exportify separa varios artistas con comas: el primero es el principal.
                artist = artist?.let { row.getOrNull(it) }?.substringBefore(',')?.trim().orEmpty(),
                durationMs = duration?.let { row.getOrNull(it) }?.trim()?.toLongOrNull(),
                location = location?.let { row.getOrNull(it) }?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
        return ParsedPlaylist(fallbackName, entries)
    }

    private fun csvField(value: String): String = if (value.any { it in CSV_SPECIAL }) "\"" + value.replace("\"", "\"\"") + "\"" else value

    private fun List<Track>.closestTo(durationMs: Long?): Track? =
        if (durationMs == null) first() else minBy { abs(it.durationMs - durationMs) }

    /** Comparación tolerante: sin acentos, sin mayúsculas, sin signos. */
    private fun key(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(MARKS, "")
        .lowercase()
        .replace(NON_ALPHANUMERIC, "")

    private fun String.oneLine(): String = replace('\n', ' ').replace('\r', ' ')

    private const val ARTIST_SEPARATOR = " - "
    private val CSV_SPECIAL = setOf(',', '"', '\n', '\r')
    private val CSV_HEADER = listOf("title", "artist", "album", "duration_ms", "uri")
    private val MARKS = Regex("\\p{Mn}+")
    private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
    private const val BOM = ""
    private const val MS_PER_SECOND = 1_000L
    private const val DURATION_TOLERANCE_MS = 3_000L
}

/** CSV con comillas (RFC 4180): comas y saltos de línea dentro de un campo entre comillas, `""` para una comilla. */
private class CsvReader(private val text: String) {
    private val rows = mutableListOf<List<String>>()
    private val row = mutableListOf<String>()
    private val field = StringBuilder()
    private var quoted = false
    private var index = 0

    fun rows(): List<List<String>> {
        while (index < text.length) {
            read(text[index])
            index++
        }
        endRow()
        return rows
    }

    private fun read(char: Char) {
        when {
            quoted && char == '"' && text.getOrNull(index + 1) == '"' -> {
                field.append('"')
                index++
            }

            char == '"' -> quoted = !quoted

            quoted -> field.append(char)

            char == ',' -> endField()

            char == '\n' || char == '\r' -> {
                if (char == '\r' && text.getOrNull(index + 1) == '\n') index++
                endRow()
            }

            else -> field.append(char)
        }
    }

    private fun endField() {
        row += field.toString()
        field.clear()
    }

    private fun endRow() {
        endField()
        if (row.any { it.isNotBlank() }) rows += row.toList()
        row.clear()
    }
}
