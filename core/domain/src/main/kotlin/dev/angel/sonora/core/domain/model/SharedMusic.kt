package dev.angel.sonora.core.domain.model

import java.net.URLEncoder

/**
 * Compartir una canción o una lista desde Surco: un texto que se lee bien en cualquier app (WhatsApp, Telegram) con un
 * enlace de YouTube Music por canción, que cualquiera puede abrir aunque no tenga Surco. Si quien lo recibe sí lo tiene
 * y lo comparte a Surco (o lo pega en "Importar desde un enlace"), la canción suena y la lista se importa con su nombre.
 *
 * Las canciones del teléfono o de otros catálogos no tienen un enlace propio: llevan uno de búsqueda en YouTube Music
 * con su título y artista, y al importar se buscan por esos datos.
 */
object SharedMusic {
    /** Una canción de un texto compartido; [youtubeId] es null si solo traía título y artista (enlace de búsqueda). */
    data class Song(val title: String, val artist: String, val youtubeId: String?)

    /** Lo que trae un texto compartido: [name] es el nombre de la lista (null si era una sola canción). */
    data class Shared(val name: String?, val songs: List<Song>)

    /** El enlace de la canción: el suyo de YouTube Music o, si no tiene, una búsqueda con su título y artista. */
    fun songLink(track: Track): String {
        val youtube = RemoteTrack.parseUri(track.uri)?.takeIf { it.first == TrackSource.YOUTUBE }?.second
        return youtube?.let { WATCH + it } ?: (SEARCH + URLEncoder.encode(describe(track), Charsets.UTF_8.name()))
    }

    /** "Título — Artista" y su enlace debajo. */
    fun songText(track: Track): String = describe(track) + "\n" + songLink(track)

    /**
     * La lista: su nombre entre comillas, cuántas canciones son y cada una numerada con su enlace debajo (hasta
     * [MAX_SHARED]; las demás solo se cuentan, para no mandar un mensaje enorme).
     */
    fun playlistText(name: String, tracks: List<Track>, countLabel: String, moreLabel: (Int) -> String): String = buildString {
        append("«").append(name).append("» · ").append(countLabel).append('\n')
        tracks.take(MAX_SHARED).forEachIndexed { i, track ->
            append('\n').append(i + 1).append(". ").append(describe(track)).append('\n').append(songLink(track))
        }
        if (tracks.size > MAX_SHARED) append("\n\n").append(moreLabel(tracks.size - MAX_SHARED))
    }

    /**
     * Para alguien que tiene Surco: "Título — Artista", [hint] (cómo abrirla) y el código `surco://cancion/…`, sin enlaces
     * de YouTube. Se abre compartiéndolo a Surco, tocándolo (si la app de mensajes lo vuelve enlace) o copiándolo y
     * abriendo Surco.
     */
    fun surcoSongText(track: Track, hint: String): String = SONG_MARK + describe(track) + "\n" + surcoSongCode(track) + "\n\n" + hint

    /** La lista para alguien con Surco: los nombres a la vista y toda la lista (hasta [MAX_CODED]) en un solo código. */
    fun surcoPlaylistText(name: String, tracks: List<Track>, countLabel: String, hint: String, moreLabel: (Int) -> String): String =
        buildString {
            append("«").append(name).append("» · ").append(countLabel).append('\n')
            tracks.take(MAX_SHARED).forEachIndexed { i, track -> append('\n').append(i + 1).append(". ").append(describe(track)) }
            if (tracks.size > MAX_SHARED) append("\n").append(moreLabel(tracks.size - MAX_SHARED))
            append("\n\n").append(LIST_CODE).append(encodeList(name, tracks.take(MAX_CODED)))
            append("\n\n").append(hint)
        }

    /** ¿Trae un código de Surco? (para ofrecer abrirlo al ver que se copió). */
    fun hasSurcoCode(text: String): Boolean = SURCO_CODE.containsMatchIn(text)

    /**
     * Lee un texto compartido: un código de Surco, o cada enlace de YouTube o YouTube Music (de una canción o de una
     * búsqueda) con la línea de arriba como "Título — Artista". Null si no trae ninguno (p. ej. el enlace de una lista
     * de YouTube, que lee otro lector).
     */
    fun parse(text: String): Shared? {
        val listCode = LIST_CODE_REGEX.find(text)?.groupValues?.get(1)
        return when {
            listCode != null -> decodeList(listCode)
            "list=" in text -> null
            else -> parseLinks(text)
        }
    }

    /** Un enlace (o código de canción) por canción, con su "Título — Artista" en la línea de arriba. */
    private fun parseLinks(text: String): Shared? {
        var described: String? = null
        val songs = mutableListOf<Song>()
        text.lineSequence().map { it.trim().take(MAX_LINE) }.filter(String::isNotEmpty).forEach { line ->
            val url = URL.find(line)?.value
            val id = url?.let { videoId(it) ?: surcoSongId(it) }
            val query = url?.let { searchQuery(it) ?: surcoSongQuery(it) }
            when {
                id != null || query != null -> {
                    val (title, artist) = split(described?.takeIf { it.isNotBlank() } ?: query.orEmpty())
                    if (id != null || title.isNotBlank()) songs += Song(title, artist, id)
                    described = null
                }

                url == null -> described = line.replace(NUMBERING, "").removePrefix(SONG_MARK)
            }
        }
        if (songs.isEmpty()) return null
        // Nadie comparte más: un texto con miles de enlaces buscaría cada uno en internet.
        while (songs.size > MAX_CODED) songs.removeAt(songs.lastIndex)
        val name = NAME.find(text.lineSequence().first())?.groupValues?.get(1)?.takeIf { songs.size > 1 }
        return Shared(name, songs)
    }

    private fun youtubeId(track: Track): String? = RemoteTrack.parseUri(track.uri)?.takeIf { it.first == TrackSource.YOUTUBE }?.second

    private fun surcoSongCode(track: Track): String =
        youtubeId(track)?.let { SONG_CODE + it } ?: (SONG_CODE + "?q=" + URLEncoder.encode(describe(track), Charsets.UTF_8.name()))

    private fun surcoSongId(url: String): String? = SONG_CODE_ID.find(url)?.groupValues?.get(1)

    private fun surcoSongQuery(url: String): String? = SONG_CODE_QUERY.find(url)?.groupValues?.get(1)?.let(::decodeQuery)

    /**
     * Un `%` mal escrito no es un escape: queda tal cual. El enlace puede venir de cualquier página web, y sin atraparlo
     * bastaba tocar `surco://cancion/?q=%zz` para cerrar la app.
     */
    private fun decodeQuery(text: String): String = try {
        java.net.URLDecoder.decode(text, Charsets.UTF_8.name())
    } catch (_: IllegalArgumentException) {
        text
    }

    /** Nombre y una línea por canción (id, título, artista separados por tabulador), comprimido y en base64 para enlaces. */
    private fun encodeList(name: String, tracks: List<Track>): String {
        val plain = buildString {
            append(name.replace(SEPARATORS, " "))
            tracks.forEach { t ->
                append('\n').append(youtubeId(t).orEmpty()).append('\t').append(t.title.replace(SEPARATORS, " "))
                    .append('\t').append(t.artist.replace(SEPARATORS, " "))
            }
        }
        val packed = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.DeflaterOutputStream(out, java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION)).use {
                it.write(plain.toByteArray(Charsets.UTF_8))
            }
        }.toByteArray()
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(packed)
    }

    private fun decodeList(code: String): Shared? {
        val plain = try {
            val packed = java.util.Base64.getUrlDecoder().decode(code)
            java.util.zip.InflaterInputStream(packed.inputStream()).use(::readList)
        } catch (
            // Un código cortado o alterado: como si no hubiera código.
            @Suppress("SwallowedException") _: IllegalArgumentException,
        ) {
            return null
        } catch (
            @Suppress("SwallowedException") _: java.io.IOException,
        ) {
            return null
        }
        val lines = plain.split('\n')
        val songs = lines.drop(1).take(MAX_CODED).mapNotNull { line ->
            val parts = line.split('\t')
            val id = parts.getOrNull(0)?.takeIf { it.length == VIDEO_ID_LENGTH }
            val title = parts.getOrNull(1).orEmpty()
            Song(title, parts.getOrNull(2).orEmpty(), id).takeIf { id != null || title.isNotBlank() }
        }
        return Shared(lines.first().takeIf { it.isNotBlank() && songs.size > 1 }, songs).takeIf { songs.isNotEmpty() }
    }

    /** Con tope: un código corto y malicioso se podía inflar a cientos de MB y dejar la app sin memoria. */
    private fun readList(input: java.io.InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toString(Charsets.UTF_8.name())
            out.write(buffer, 0, read)
            if (out.size() > MAX_LIST_BYTES) throw java.io.IOException("Lista demasiado grande")
        }
    }

    private fun describe(track: Track): String = if (track.artist.isBlank()) track.title else "${track.title}$DASH${track.artist}"

    private fun split(line: String): Pair<String, String> = line.substringBefore(DASH).trim() to
        line.substringAfter(DASH, "").trim()

    private fun videoId(url: String): String? {
        val match = VIDEO.find(url) ?: return null
        return match.groupValues[1].takeIf { it.length == VIDEO_ID_LENGTH }
    }

    private fun searchQuery(url: String): String? = SEARCH_QUERY.find(url)?.groupValues?.get(1)?.let(::decodeQuery)

    private const val WATCH = "https://music.youtube.com/watch?v="
    private const val SEARCH = "https://music.youtube.com/search?q="
    private const val DASH = " — "
    private const val MAX_SHARED = 200

    /**
     * Letras de cada renglón que se miran: un título, un artista y su enlace caben de sobra. Otra app puede compartir un
     * renglón de un millón de letras, y su "título" se quedaba en la biblioteca haciéndola lenta o imposible de abrir.
     */
    private const val MAX_LINE = 2_048

    /** Canciones dentro del código de una lista: unas 500 caben de sobra en un mensaje de WhatsApp. */
    private const val MAX_CODED = 500

    /** [MAX_CODED] canciones con nombres largos ocupan unos 100 KB. */
    private const val MAX_LIST_BYTES = 512 * 1024
    private const val BUFFER_BYTES = 8 * 1024
    private const val SONG_CODE = "surco://cancion/"
    private const val LIST_CODE = "surco://lista/"
    private val SURCO_CODE = Regex("""surco://(?:cancion|lista)/\S+""")
    private val SONG_CODE_ID = Regex("""^surco://cancion/([A-Za-z0-9_-]{11})(?:$|[^A-Za-z0-9_-])""")
    private val SONG_CODE_QUERY = Regex("""^surco://cancion/\?q=([^&\s]+)""")
    private val LIST_CODE_REGEX = Regex("""surco://lista/([A-Za-z0-9_-]+)""")
    private val SEPARATORS = Regex("""[\t\n\r]""")

    /** Marca de la canción en el texto para Surco; al leerlo se quita. */
    private const val SONG_MARK = "🎵 "
    private const val VIDEO_ID_LENGTH = 11
    private val URL = Regex("""(?:https?|surco)://\S+""")
    private val VIDEO = Regex("""(?:youtube\.com/(?:watch\?(?:\S*&)?v=|shorts/)|youtu\.be/)([A-Za-z0-9_-]{11})""")
    private val SEARCH_QUERY = Regex("""music\.youtube\.com/search\?q=([^&\s]+)""")
    private val NUMBERING = Regex("""^\d+\.\s+""")
    private val NAME = Regex("""^«(.+)»""")
}
