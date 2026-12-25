package dev.angel.sonora.core.domain.model

import java.text.Normalizer
import kotlin.math.abs

/** Formatos para pasar listas entre apps (plan: "Importar/exportar M3U y CSV"). */
enum class PlaylistFormat(val extension: String, val mimeType: String) {
    M3U("m3u8", "audio/x-mpegurl"),
    CSV("csv", "text/csv"),
}

/** Una fila de un archivo de lista: lo que haga falta para encontrar la canción en este teléfono o en línea. */
data class PlaylistFileEntry(
    val title: String,
    val artist: String,
    val durationMs: Long? = null,
    val location: String? = null,
    val album: String? = null,
    val youtubeId: String? = null,
)

/** Una lista del archivo; [liked]: no es una lista sino lo marcado como favorito, y va a "Me gusta". */
data class ParsedPlaylist(val name: String?, val entries: List<PlaylistFileEntry>, val liked: Boolean = false)

/**
 * Lectura y escritura de listas en M3U (con `#EXTINF`, como la mayoría de reproductores) y CSV (el de cualquier app o
 * página: ver [SongTable]). Al importar, cada fila se busca en la biblioteca por ubicación, luego por título y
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

    /**
     * Las listas del archivo (un M3U trae una; un CSV puede traer varias y los favoritos), según su contenido o su
     * extensión. Las filas sin título se saltan; vacío si no es un archivo de listas.
     */
    fun parse(text: String, fileName: String?): List<ParsedPlaylist> {
        val clean = text.removePrefix(BOM)
        val baseName = fileName?.substringAfterLast('/')?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
        val isM3u =
            clean.trimStart().startsWith("#EXTM3U") || fileName.orEmpty().lowercase().let { it.endsWith(".m3u") || it.endsWith(".m3u8") }
        return if (isM3u) listOf(parseM3u(clean, baseName)) else SongTable.read(clean, baseName)
    }

    /** Una canción de la biblioteca por fila (null si no se encontró), en el mismo orden. */
    fun match(entries: List<PlaylistFileEntry>, library: List<Track>): List<Track?> {
        val byLocation = library.associateBy { it.uri }
        val byTitleArtist = library.groupBy { key(it.title) + "|" + key(it.artist) }
        val byTitle = library.groupBy { key(it.title) }
        return entries.map { entry ->
            entry.location?.let(byLocation::get)
                ?: byTitleArtist[key(entry.title) + "|" + key(entry.artist)]?.closestTo(entry.durationMs)
                // "Otra Banda, Invitado" en la otra app puede ser solo "Otra Banda" en tu archivo.
                ?: byTitleArtist[key(entry.title) + "|" + key(entry.artist.substringBefore(','))]?.closestTo(entry.durationMs)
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
