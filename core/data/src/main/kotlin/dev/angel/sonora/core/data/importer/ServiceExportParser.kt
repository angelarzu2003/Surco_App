package dev.angel.sonora.core.data.importer

import dev.angel.sonora.core.domain.model.PlaylistFileEntry
import dev.angel.sonora.core.domain.model.PlaylistFiles
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.ExportService
import dev.angel.sonora.core.domain.repository.ExportedPlay
import dev.angel.sonora.core.domain.repository.ExportedPlaylist
import dev.angel.sonora.core.domain.repository.ExportedSong
import dev.angel.sonora.core.domain.repository.ServiceExport
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.text.Normalizer
import java.util.zip.ZipInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Lee el archivo de "descarga tus datos" de otra app:
 * - **Google Takeout, YouTube y YouTube Music** (.zip; carpetas en el idioma de la cuenta): cada lista es un CSV con el
 *   ID de cada video (formato nuevo: "Video ID, …"; el viejo trae antes un bloque con el título de la lista). La
 *   biblioteca de YouTube Music ("music library songs.csv") y el historial (watch-history.json) dan títulos y artistas.
 * - **Spotify, "Descargar tus datos de la cuenta"** (.zip): `Playlist1.json`… con las listas y `YourLibrary.json` con
 *   las canciones guardadas.
 * - **Cualquier otra app**: un CSV o M3U con sus canciones (el de Tune My Music para Pandora, Apple Music, Deezer…), suelto
 *   o varios en un .zip ([PlaylistFiles]).
 * Solo se leen esos archivos, con topes por archivo y en total: un .zip enorme (Takeout de todo Google) o dañado no
 * llena la memoria. El historial no tiene tope: se lee entrada por entrada ([TakeoutHistory]).
 */
object ServiceExportParser {
    private const val MAX_FILE_BYTES = 20 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 60 * 1024 * 1024
    private const val MAX_FILES = 3_000
    private const val BUFFER = 64 * 1024

    /** Un oyente de años tiene decenas de miles de escuchas: más que esto es un archivo dañado. */
    private const val MAX_PLAYS = 300_000

    /** Excel y Takeout a veces empiezan el CSV con esta marca invisible. */
    private const val BYTE_ORDER_MARK = "\uFEFF"

    /** Así empieza todo .zip: el nombre no siempre lo dice. */
    private const val ZIP_MARK = "PK"

    private val json = Json { ignoreUnknownKeys = true }
    private val YOUTUBE_ID = Regex("^[A-Za-z0-9_-]{11}$")

    /** "Música que me gusta" en los idiomas de Takeout: pasa a "Me gusta" de Surco. */
    private val LIKED_MUSIC = setOf("liked music", "musica que me gusta", "musica que te gusta", "music you liked")

    /** "Ver más tarde" de YouTube: no se importa como lista. */
    private val WATCH_LATER = setOf("watch later", "ver mas tarde")
    private val NOT_ALPHANUMERIC = Regex("[^a-z0-9]+")
    private val EXTENSIONS = setOf("csv", "json", "m3u", "m3u8", "txt")
    private val WINDOWS = Charset.forName("windows-1252")
    private val UTF16_MARKS = setOf<Pair<Byte, Byte>>(0xFF.toByte() to 0xFE.toByte(), 0xFE.toByte() to 0xFF.toByte())
    private val VIDEOS_SUFFIX = Regex("[\\s_-]+v[ií]deos?$", RegexOption.IGNORE_CASE)

    /** Un .zip o un solo archivo ([name] dice cuál); null si no trae nada que se reconozca. */
    fun read(input: InputStream, name: String?): ServiceExport? {
        val file = input.buffered(BUFFER)
        file.mark(ZIP_MARK.length)
        val zipped = ZIP_MARK.all { file.read() == it.code }
        file.reset()
        val parts = TakeoutParts()
        val files = if (zipped) unzip(file, parts) else listOfNotNull(single(file, name.orEmpty(), parts))
        return parse(files, parts)
    }

    /** Un archivo suelto se eligió a propósito: un CSV vale como lista aunque su carpeta no diga "playlists". */
    private fun single(input: InputStream, name: String, parts: TakeoutParts): Pair<String, String>? {
        val lower = name.lowercase()
        return when {
            isHistory(lower) || lower.endsWith(".html") -> null.also { readHistory(lower, input, parts) }
            lower.endsWith(".json") || isPlaylistPath(lower) -> name to readText(input)
            else -> "playlists/$name" to readText(input)
        }
    }

    /**
     * Solo los archivos de la carpeta de YouTube (Takeout), los de Spotify y las listas sueltas: un Takeout de todo
     * Google (fotos, videos, miles de JSON de Fotos) puede pesar decenas de GB; todo lo demás se salta sin guardarlo. Los
     * topes cuentan solo lo que se guarda.
     */
    private fun unzip(input: InputStream, parts: TakeoutParts): List<Pair<String, String>> {
        val files = mutableListOf<Pair<String, String>>()
        var total = 0L
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && files.size < MAX_FILES && total < MAX_TOTAL_BYTES) {
                val path = entry.name.replace('\\', '/')
                if (!entry.isDirectory && isRelevant(path)) {
                    if (isHistory(path.lowercase())) {
                        readHistory(path.lowercase(), zip, parts)
                    } else {
                        val text = readText(zip)
                        total += text.length
                        files += path to text
                    }
                }
                entry = zip.nextEntry
            }
        }
        return files
    }

    /** Lo que puede traer canciones: la carpeta de YouTube de Takeout, los archivos de la cuenta de Spotify o listas sueltas. */
    internal fun isRelevant(path: String): Boolean {
        val lower = path.lowercase()
        if (lower.substringAfterLast('.') !in EXTENSIONS && !isHistory(lower)) return false
        val file = lower.substringAfterLast('/')
        val spotify = file.startsWith("playlist") || file.startsWith("yourlibrary") || "spotify" in lower
        // Fuera de un Takeout (un .zip propio con las listas) también vale, salvo que sea otra cosa de Google.
        val takeout = lower.startsWith("takeout/")
        return spotify || "youtube" in lower || !takeout
    }

    /** Hasta [MAX_FILE_BYTES]; si el archivo es más grande, se lee solo el principio (y se ignora si queda roto). */
    private fun readText(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (out.size() < MAX_FILE_BYTES) {
            val read = input.read(buffer, 0, minOf(buffer.size, MAX_FILE_BYTES - out.size()))
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return decode(out.toByteArray())
    }

    /** UTF-8 casi siempre; iTunes guarda sus listas en UTF-16 y los M3U viejos en el alfabeto de Windows. */
    private fun decode(bytes: ByteArray): String {
        val wide = bytes.size > 1 && (bytes[0] to bytes[1]) in UTF16_MARKS
        val text = when {
            wide -> bytes.toString(Charsets.UTF_16)
            else -> runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrElse { bytes.toString(WINDOWS) }
        }
        return text.removePrefix(BYTE_ORDER_MARK)
    }

    /** [files]: ruta y contenido de cada archivo que no es el historial (ese ya está en [parts]). */
    private fun parse(files: List<Pair<String, String>>, parts: TakeoutParts): ServiceExport? {
        val youtube = parseYouTube(files, parts)
        val found = sequenceOf(youtube, parseSpotify(files), parseLists(files)).filterNotNull()
        return found.firstOrNull { !it.isEmpty } ?: found.firstOrNull()
    }

    // --- Listas de cualquier otra app (CSV, M3U) ---

    private fun parseLists(files: List<Pair<String, String>>): ServiceExport? {
        val lists = files
            .filterNot { (path, _) -> path.endsWith(".json", true) }
            .flatMap { (path, text) -> PlaylistFiles.parse(text, path) }
        val (liked, playlists) = lists.partition { it.liked }
        if (lists.isEmpty()) return null
        return ServiceExport(
            ExportService.OTHER,
            playlists.map { list -> ExportedPlaylist(list.name ?: DEFAULT_NAME, list.entries.map(::songOf)) },
            liked.flatMap { it.entries }.map(::songOf),
        )
    }

    private fun songOf(entry: PlaylistFileEntry): ExportedSong {
        // Una canción en línea que Surco mismo exportó lleva su enlace: no hace falta buscarla.
        val exported = entry.location?.let(RemoteTrack::parseUri)?.takeIf { it.first == TrackSource.YOUTUBE }?.second
        return ExportedSong(
            title = entry.title,
            artist = entry.artist.ifBlank { null },
            album = entry.album,
            youtubeId = entry.youtubeId ?: exported,
            durationMs = entry.durationMs ?: 0,
            location = entry.location,
        )
    }

    // --- YouTube y YouTube Music (Google Takeout) ---

    /** Lo que se va juntando al leer un Takeout. */
    private class TakeoutParts {
        val known = HashMap<String, ExportedSong>()
        val playlists = mutableListOf<ExportedPlaylist>()
        val history = mutableListOf<ExportedPlay>()
        var recognized = false
    }

    private fun parseYouTube(files: List<Pair<String, String>>, parts: TakeoutParts): ServiceExport? {
        files.forEach { (path, text) -> if (path.endsWith(".csv", true)) readTakeoutCsv(path, text, parts) }
        if (!parts.recognized) return null
        val (liked, others) = parts.playlists.partition { normalize(it.name) in LIKED_MUSIC }
        return ServiceExport(
            ExportService.YOUTUBE_MUSIC,
            others,
            liked.flatMap { it.songs }.distinctBy { it.youtubeId },
            parts.known,
            parts.history.sortedBy { it.atMs },
        )
    }

    /** "watch-history.json" / "historial de reproducciones.html"; el de búsquedas no trae canciones. */
    private fun isHistory(path: String): Boolean {
        val file = path.substringAfterLast('/')
        return (file.endsWith(".json") || file.endsWith(".html")) && ("history" in path || "historial" in path) && "search" !in file &&
            "squeda" !in file
    }

    private fun readHistory(path: String, input: InputStream, parts: TakeoutParts) {
        val plays = if (path.endsWith(".html")) TakeoutHistory.readHtml(input) else TakeoutHistory.readJson(input)
        plays.take(MAX_PLAYS).forEach { (song, atMs) ->
            parts.recognized = true
            // La misma canción mil veces es un solo objeto: las escuchas casi no pesan.
            val known = parts.known.getOrPut(song.youtubeId.orEmpty()) { song }
            atMs?.let { parts.history += ExportedPlay(known, it) }
        }
    }

    /** La biblioteca de YouTube Music (con títulos) o una lista (solo IDs). Otros CSV (comentarios, canales) no. */
    private fun readTakeoutCsv(path: String, text: String, parts: TakeoutParts) {
        val rows = Csv.parse(text)
        val library = librarySongs(rows)
        if (library != null) {
            parts.recognized = true
            library.forEach { song -> song.youtubeId?.let { parts.known[it] = song } }
            if (library.isNotEmpty()) parts.playlists += ExportedPlaylist(LIBRARY_NAME, library)
            return
        }
        if (!isPlaylistPath(path.lowercase())) return
        playlistOf(path, rows)?.let {
            parts.recognized = true
            // "Ver más tarde" de YouTube son videos para después: se ofrece, pero desmarcada.
            parts.playlists += if (normalize(it.name) in WATCH_LATER) it.copy(suggested = false) else it
        }
    }

    /** En Takeout las listas van en "playlists" ("listas de reproducción" en español). */
    private fun isPlaylistPath(path: String): Boolean = "playlist" in path || "lista" in path

    /**
     * La columna del ID de video ("ID de video", "Video ID", "Video Id"): por palabras enteras. En playlists.csv,
     * "Agregar los videos nuevos a la parte superior" lleva "vi-d-eos" y no es un ID.
     */
    private fun isVideoIdColumn(header: String): Boolean {
        val words = header.split(NOT_ALPHANUMERIC).filter { it.isNotEmpty() }
        return "id" in words && words.any { it.startsWith("video") }
    }

    /** La biblioteca de YouTube Music: ID de video y título de la canción en la misma fila. */
    private fun librarySongs(rows: List<List<String>>): List<ExportedSong>? {
        val header = rows.firstOrNull()?.map(::normalize) ?: return null
        val id = header.indexOfFirst(::isVideoIdColumn)
        val title = header.indexOfFirst { ("song" in it || "cancion" in it) && ("title" in it || "titulo" in it) }
        if (id < 0 || title < 0) return null
        val album = header.indexOfFirst { "album" in it }
        val artists = header.indices.filter { "artist" in header[it] }
        return rows.drop(1).mapNotNull { row ->
            val videoId = row.getOrNull(id)?.trim()?.takeIf { YOUTUBE_ID.matches(it) } ?: return@mapNotNull null
            ExportedSong(
                title = row.getOrNull(title)?.trim()?.ifBlank { null },
                artist = artists.mapNotNull { row.getOrNull(it)?.trim()?.ifBlank { null } }.joinToString(", ").ifBlank { null },
                album = row.getOrNull(album)?.trim()?.ifBlank { null },
                youtubeId = videoId,
            )
        }
    }

    /**
     * Una lista: el bloque con la columna del ID de video. En el formato viejo, el bloque de arriba trae el título de la
     * lista; si no, el nombre sale del archivo ("Mi lista-videos.csv" → "Mi lista").
     */
    private fun playlistOf(path: String, rows: List<List<String>>): ExportedPlaylist? {
        val headerAt = rows.indexOfFirst { row -> row.map(::normalize).any(::isVideoIdColumn) }
        if (headerAt < 0) return null
        val idColumn = rows[headerAt].map(::normalize).indexOfFirst(::isVideoIdColumn)
        val songs = rows.drop(headerAt + 1)
            .mapNotNull { row -> row.getOrNull(idColumn)?.trim()?.takeIf { YOUTUBE_ID.matches(it) } }
            .map { ExportedSong(youtubeId = it) }
        val oldTitle = rows.take(headerAt).let { block ->
            val head = block.firstOrNull()?.map(::normalize).orEmpty()
            val column = head.indexOfFirst { it == "title" || it == "titulo" }
            block.getOrNull(1)?.getOrNull(column)?.trim()?.ifBlank { null }
        }
        // "Mi lista-videos.csv" o "Mi lista videos.csv" (Takeout en español) → "Mi lista".
        val fileName = path.substringAfterLast('/').substringBeforeLast('.').replace(VIDEOS_SUFFIX, "").trim()
        return ExportedPlaylist(oldTitle ?: fileName.ifBlank { DEFAULT_NAME }, songs)
    }

    // --- Spotify ---

    private fun parseSpotify(files: List<Pair<String, String>>): ServiceExport? {
        val playlists = mutableListOf<ExportedPlaylist>()
        val liked = mutableListOf<ExportedSong>()
        var recognized = false
        files.filter { (path, _) -> path.endsWith(".json", true) }.forEach { (path, text) ->
            val file = path.substringAfterLast('/').lowercase()
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return@forEach
            when {
                file.startsWith("playlist") && root["playlists"] is JsonArray -> {
                    recognized = true
                    (root["playlists"] as JsonArray).forEach { element ->
                        val list = element as? JsonObject ?: return@forEach
                        val songs = (list["items"] as? JsonArray).orEmpty().mapNotNull { item ->
                            val track = (item as? JsonObject)?.get("track") as? JsonObject ?: return@mapNotNull null
                            spotifySong(track.string("trackName"), track.string("artistName"), track.string("albumName"))
                        }
                        playlists += ExportedPlaylist(list.string("name") ?: DEFAULT_NAME, songs)
                    }
                }

                file.startsWith("yourlibrary") && root["tracks"] is JsonArray -> {
                    recognized = true
                    (root["tracks"] as JsonArray).forEach { item ->
                        val track = item as? JsonObject ?: return@forEach
                        spotifySong(track.string("track"), track.string("artist"), track.string("album"))?.let(liked::add)
                    }
                }
            }
        }
        if (!recognized) return null
        return ServiceExport(ExportService.SPOTIFY, playlists, liked)
    }

    private fun spotifySong(title: String?, artist: String?, album: String?): ExportedSong? {
        if (title.isNullOrBlank() || artist.isNullOrBlank()) return null
        return ExportedSong(title = title.trim(), artist = artist.trim(), album = album?.trim()?.ifBlank { null })
    }

    // --- Ayudas ---

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonElement)?.let {
        runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()
    }

    /** Sin acentos ni mayúsculas, para reconocer columnas y nombres en cualquier idioma. */
    internal fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase()
        .trim()

    const val LIBRARY_NAME = "Tu biblioteca de YouTube Music"
    const val DEFAULT_NAME = "Lista importada"

    /** CSV con comillas (RFC 4180): comas y saltos de línea dentro de un campo entre comillas. */
    internal object Csv {
        fun parse(text: String): List<List<String>> = Reader(text).readAll()

        private class Reader(private val text: String) {
            private val rows = mutableListOf<List<String>>()
            private var row = mutableListOf<String>()
            private val field = StringBuilder()
            private var quoted = false
            private var i = 0

            fun readAll(): List<List<String>> {
                while (i < text.length) {
                    if (quoted) inQuotes(text[i]) else outside(text[i])
                    i++
                }
                if (field.isNotEmpty() || row.isNotEmpty()) endRow()
                return rows
            }

            private fun inQuotes(c: Char) {
                when {
                    c == '"' && text.getOrNull(i + 1) == '"' -> {
                        field.append('"')
                        i++
                    }

                    c == '"' -> quoted = false

                    else -> field.append(c)
                }
            }

            private fun outside(c: Char) {
                when (c) {
                    '"' -> quoted = true

                    ',' -> endField()

                    '\r', '\n' -> {
                        if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                        endRow()
                    }

                    else -> field.append(c)
                }
            }

            private fun endField() {
                row += field.toString()
                field.clear()
            }

            /** Una línea vacía separa bloques (formato viejo de Takeout): queda como fila vacía. */
            private fun endRow() {
                endField()
                rows += if (row.size == 1 && row[0].isEmpty()) emptyList() else row
                row = mutableListOf()
            }
        }
    }
}
