package dev.angel.sonora.core.domain.model

import java.text.Normalizer

/**
 * Una tabla de canciones (CSV) de cualquier app o página: Tune My Music (Pandora, Apple Music, Deezer…; un solo archivo
 * con varias listas y los favoritos), Soundiiz, Exportify (Spotify), el .txt de iTunes o la que exporta Surco. Las
 * columnas se reconocen por su nombre, en cualquier orden, y se separan con coma, punto y coma o tabulador.
 */
internal object SongTable {

    /** Las listas del archivo, en su orden; vacío si no es una tabla de canciones. [fileName]: la lista que no dice su nombre. */
    fun read(text: String, fileName: String?): List<ParsedPlaylist> {
        val rows = CsvReader(text, separatorOf(text)).rows()
        val columns = rows.firstOrNull()?.let(::Columns) ?: return emptyList()
        // Sin artista no es una lista de canciones (una de contactos también trae "Nombre").
        if (columns.title < 0 || columns.artist < 0) return emptyList()
        val songs = LinkedHashMap<ListName, MutableList<PlaylistFileEntry>>()
        rows.asSequence().drop(1).forEach { row ->
            val entry = entryOf(row, columns) ?: return@forEach
            songs.getOrPut(listNameOf(row, columns, fileName)) { mutableListOf() } += entry
        }
        return songs.map { (list, entries) -> ParsedPlaylist(list.name, entries, list.liked) }
    }

    private data class ListName(val name: String?, val liked: Boolean)

    /** Dónde está cada dato (-1 si el archivo no lo trae). */
    private class Columns(header: List<String>) {
        private val names = header.map { plain(it) }
        val title = first(TITLES)
        val artist = first(ARTISTS)
        val album = first(ALBUMS)
        val duration = first(DURATIONS)
        val location = first(LOCATIONS)
        val playlist = first(PLAYLISTS)
        val type = first(TYPES)
        val youtube = names.indexOfFirst { it.startsWith("youtube") && it.endsWith("id") }

        /** "Track Duration (ms)", "duration_ms": milisegundos; sin decirlo, casi siempre son segundos. */
        val inMillis = names.getOrNull(duration)?.contains("ms") == true

        /** El primer nombre que aparezca, en el orden de [wanted]: "track name" gana a "name". */
        private fun first(wanted: List<String>): Int = wanted.firstNotNullOfOrNull { name ->
            names.indexOf(name).takeIf { it >= 0 }
        } ?: -1
    }

    private fun entryOf(row: List<String>, columns: Columns): PlaylistFileEntry? {
        // Tune My Music también guarda artistas y álbumes favoritos: esas filas no son canciones.
        val type = row.cell(columns.type)?.let(::plain).orEmpty()
        val title = row.cell(columns.title)
        if (title == null || NOT_SONGS.any { it in type }) return null
        return PlaylistFileEntry(
            title = title,
            // Exportify separa ahora los artistas con punto y coma.
            artist = row.cell(columns.artist)?.split(';')?.joinToString(", ") { it.trim() }.orEmpty(),
            durationMs = row.cell(columns.duration)?.let { duration(it, columns.inMillis) },
            location = row.cell(columns.location),
            album = row.cell(columns.album),
            youtubeId = row.cell(columns.youtube)?.takeIf { YOUTUBE_ID.matches(it) },
        )
    }

    private fun listNameOf(row: List<String>, columns: Columns, fileName: String?): ListName {
        val name = row.cell(columns.playlist)
        val type = row.cell(columns.type)?.let(::plain).orEmpty()
        val liked = LIKED_TYPES.any { it in type } || name?.let(::plain) in LIKED_NAMES
        return ListName(if (liked) null else name ?: fileName, liked)
    }

    private fun List<String>.cell(index: Int): String? = getOrNull(index)?.trim()?.ifEmpty { null }

    /** "157s", "3:45", "1:02:03", "225" o "225000" (milisegundos); null si no se entiende. */
    private fun duration(text: String, inMillis: Boolean): Long? {
        if (':' in text) {
            val parts = text.split(':').map { it.trim().toLongOrNull() ?: return null }
            return parts.fold(0L) { total, part -> total * SECONDS_PER_MINUTE + part } * MS_PER_SECOND
        }
        val number = text.removeSuffix("s").trim().toDoubleOrNull()?.toLong() ?: return null
        return if (inMillis || number >= CLEARLY_MILLIS) number else number * MS_PER_SECOND
    }

    /** El que más se repite en la primera línea, fuera de las comillas: Excel en español separa con punto y coma. */
    private fun separatorOf(text: String): Char {
        val header = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().replace(QUOTED, "")
        return SEPARATORS.maxBy { separator -> header.count { it == separator } }
    }

    /** Sin acentos, mayúsculas ni signos: "Artist name(s)", "artist_name" y "Artista" se comparan igual. */
    private fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(MARKS, "")
        .lowercase()
        .replace(SIGNS, " ")
        .trim()

    /** Separadas por barras; cada una ya sin acentos ni signos ([plain]). */
    private fun names(text: String): List<String> = text.split('|')

    private val TITLES = names("track name|track title|song name|song title|title|titulo|song|track|cancion|name|nombre")
    private val ARTISTS = names("artist name s|artist names|artist name|track artist|artists|artist s|artist|artista|artistas")
    private val ALBUMS = names("album name|album title|album")
    private val DURATIONS = names("track duration ms|duration ms|duracion ms|track duration|duration|duracion|total time|time")
    private val LOCATIONS = listOf("uri", "location", "path", "ubicacion", "file")
    private val PLAYLISTS = listOf("playlist name", "playlist title", "playlist", "nombre de la lista", "lista")
    private val TYPES = listOf("type", "tipo")

    /** "Favorite" / "Liked" en la columna del tipo, y los nombres con que cada app guarda lo que te gusta. */
    private val LIKED_TYPES = listOf("favorite", "favourite", "favorito", "liked")
    private val LIKED_NAMES = names(
        "my thumbs up|thumbs up|liked songs|favorite songs|favourite songs|favorites songs|favorite tracks|loved tracks|" +
            "liked music|canciones que te gustan|canciones favoritas|me gusta",
    ).toSet()
    private val NOT_SONGS = listOf("artist", "album")

    private val SEPARATORS = listOf(',', ';', '\t')
    private val QUOTED = Regex("\"[^\"]*\"")
    private val MARKS = Regex("\\p{Mn}+")
    private val SIGNS = Regex("[^\\p{L}\\p{N}]+")
    private val YOUTUBE_ID = Regex("[A-Za-z0-9_-]{11}")
    private const val SECONDS_PER_MINUTE = 60
    private const val MS_PER_SECOND = 1_000L

    /** 10.000 segundos son casi tres horas: un número así, sin unidad, son milisegundos. */
    private const val CLEARLY_MILLIS = 10_000L
}

/** CSV con comillas (RFC 4180): separadores y saltos de línea dentro de un campo entre comillas, `""` para una comilla. */
internal class CsvReader(private val text: String, private val separator: Char = ',') {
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
            quoted -> readQuoted(char)

            // Solo al principio del campo abre comillas: iTunes no las usa y un título como 12" Mix se tragaba las demás filas.
            char == '"' && field.isBlank() -> quoted = true

            char == separator -> endField()

            char == '\n' || char == '\r' -> {
                if (char == '\r' && text.getOrNull(index + 1) == '\n') index++
                endRow()
            }

            else -> field.append(char)
        }
    }

    private fun readQuoted(char: Char) {
        when {
            char != '"' -> field.append(char)

            text.getOrNull(index + 1) == '"' -> {
                field.append('"')
                index++
            }

            else -> quoted = false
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
