package dev.angel.sonora.core.data.importer

import dev.angel.sonora.core.domain.repository.ExportService
import dev.angel.sonora.core.domain.repository.ExportedPlay
import dev.angel.sonora.core.domain.repository.ExportedPlaylist
import dev.angel.sonora.core.domain.repository.ExportedSong
import dev.angel.sonora.core.domain.repository.ServiceExport
import java.io.InputStream
import java.text.Normalizer
import java.time.Instant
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
 * Solo se leen los CSV y JSON, con topes por archivo y en total: un .zip enorme (Takeout de todo Google) o dañado no
 * llena la memoria.
 */
object ServiceExportParser {
    private const val MAX_FILE_BYTES = 20 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 200 * 1024 * 1024
    private const val MAX_FILES = 3_000
    private const val BUFFER = 64 * 1024

    /** Excel y Takeout a veces empiezan el CSV con esta marca invisible. */
    private const val BYTE_ORDER_MARK = "\uFEFF"

    private val json = Json { ignoreUnknownKeys = true }
    private val YOUTUBE_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val VIDEO_PARAM = Regex("[?&]v=([A-Za-z0-9_-]{11})")

    /** "Música que me gusta" en los idiomas de Takeout: pasa a "Me gusta" de Surco. */
    private val LIKED_MUSIC = setOf("liked music", "musica que me gusta", "musica que te gusta", "music you liked")

    /** "Ver más tarde" de YouTube: no se importa como lista. */
    private val WATCH_LATER = setOf("watch later", "ver mas tarde")
    private val NOT_ALPHANUMERIC = Regex("[^a-z0-9]+")
    private val VIDEOS_SUFFIX = Regex("[\\s_-]+v[ií]deos?$", RegexOption.IGNORE_CASE)

    /** "Watched X" / "Has visto X": el historial pone un verbo delante del título. */
    private val HISTORY_PREFIXES = listOf("Watched ", "Listened to ", "Has visto ", "Viste ", "Has escuchado ", "Escuchaste ")

    /** Un .zip o un solo .csv/.json ([name] dice cuál); null si no es una exportación que se reconozca. */
    fun read(input: InputStream, name: String?): ServiceExport? {
        val lower = name.orEmpty().lowercase()
        val files = if (lower.endsWith(".csv") || lower.endsWith(".json")) {
            // Un CSV suelto se toma como lista aunque su carpeta no diga "playlists" (se eligió a propósito).
            val path = name.orEmpty().takeIf { lower.endsWith(".json") || isPlaylistPath(lower) } ?: "playlists/${name.orEmpty()}"
            listOf(path to readText(input))
        } else {
            unzip(input)
        }
        return parse(files)
    }

    /**
     * Solo los CSV/JSON de la carpeta de YouTube (Takeout) y los de Spotify: un Takeout de todo Google (fotos, videos,
     * miles de JSON de Fotos) puede pesar decenas de GB; todo lo demás se salta sin guardarlo. Los topes cuentan solo
     * lo que se guarda.
     */
    private fun unzip(input: InputStream): List<Pair<String, String>> {
        val files = mutableListOf<Pair<String, String>>()
        var total = 0L
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && files.size < MAX_FILES && total < MAX_TOTAL_BYTES) {
                val path = entry.name.replace('\\', '/')
                if (!entry.isDirectory && isRelevant(path)) {
                    val text = readText(zip)
                    total += text.length
                    files += path to text
                }
                entry = zip.nextEntry
            }
        }
        return files
    }

    /** Lo que puede traer canciones: la carpeta de YouTube de Takeout o los archivos de la cuenta de Spotify. */
    internal fun isRelevant(path: String): Boolean {
        val lower = path.lowercase()
        if (!lower.endsWith(".csv") && !lower.endsWith(".json")) return false
        val file = lower.substringAfterLast('/')
        val spotify = file.startsWith("playlist") || file.startsWith("yourlibrary") || "spotify" in lower
        // Fuera de un Takeout (un .zip propio con las listas) también vale, salvo que sea otra cosa de Google.
        val takeout = lower.startsWith("takeout/")
        return spotify || "youtube" in lower || !takeout
    }

    /** Hasta [MAX_FILE_BYTES]; si el archivo es más grande, se lee solo el principio (y se ignora si queda roto). */
    private fun readText(input: InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (out.size() < MAX_FILE_BYTES) {
            val read = input.read(buffer, 0, minOf(buffer.size, MAX_FILE_BYTES - out.size()))
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name()).removePrefix(BYTE_ORDER_MARK)
    }

    /** [files]: ruta y contenido de cada CSV/JSON. */
    fun parse(files: List<Pair<String, String>>): ServiceExport? {
        val spotify = parseSpotify(files)
        val youtube = parseYouTube(files)
        return when {
            youtube != null && !youtube.isEmpty -> youtube
            spotify != null && !spotify.isEmpty -> spotify
            else -> youtube ?: spotify
        }
    }

    // --- YouTube y YouTube Music (Google Takeout) ---

    /** Lo que se va juntando al leer un Takeout. */
    private class TakeoutParts {
        val known = HashMap<String, ExportedSong>()
        val playlists = mutableListOf<ExportedPlaylist>()
        val history = mutableListOf<ExportedPlay>()
        var recognized = false
    }

    private fun parseYouTube(files: List<Pair<String, String>>): ServiceExport? {
        val parts = TakeoutParts()
        files.forEach { (path, text) ->
            val lower = path.lowercase()
            if (lower.endsWith(".json") && isHistoryPath(lower)) readHistory(text, parts)
            if (lower.endsWith(".csv")) readTakeoutCsv(path, text, parts)
        }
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

    private fun isHistoryPath(path: String): Boolean = "history" in path || "historial" in path

    private fun readHistory(text: String, parts: TakeoutParts) {
        val plays = runCatching { historyPlays(text) }.getOrNull() ?: return
        if (plays.isNotEmpty()) parts.recognized = true
        plays.forEach { (song, atMs) ->
            song.youtubeId?.let { id -> parts.known.putIfAbsent(id, song) }
            atMs?.let { parts.history += ExportedPlay(song, it) }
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

    /**
     * Lo escuchado en YouTube Music: la canción (también sirve para conocer títulos y artistas por ID) y cuándo sonó
     * ("time", "2024-05-01T12:34:56.789Z"; null si no viene o no se entiende).
     */
    private fun historyPlays(text: String): List<Pair<ExportedSong, Long?>> {
        val entries = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        return entries.mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val url = o.string("titleUrl") ?: return@mapNotNull null
            val music = o.string("header") == "YouTube Music" || "music.youtube.com" in url
            val id = VIDEO_PARAM.find(url)?.groupValues?.get(1)
            if (!music || id == null) return@mapNotNull null
            val raw = o.string("title").orEmpty()
            val title = HISTORY_PREFIXES.firstOrNull { raw.startsWith(it) }?.let { raw.removePrefix(it) } ?: raw
            val channel = (o["subtitles"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonObject)?.string("name") }
            val song = ExportedSong(title = title.ifBlank { null }, artist = channel?.let(::artistFromChannel), youtubeId = id)
            song to o.string("time")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
        }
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

    /** "Bad Bunny - Topic" (canal automático de YouTube Music) → "Bad Bunny". */
    private fun artistFromChannel(channel: String): String = channel.removeSuffix(" - Topic").removeSuffix(" - Tema").trim()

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
