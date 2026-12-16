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
     * Lee un texto compartido: cada enlace de YouTube o YouTube Music (de una canción o de una búsqueda) con la línea
     * de arriba como "Título — Artista". Null si no trae ninguno (p. ej. el enlace de una lista, que lee otro lector).
     */
    fun parse(text: String): Shared? {
        if ("list=" in text) return null
        var described: String? = null
        val songs = mutableListOf<Song>()
        text.lineSequence().map(String::trim).filter(String::isNotEmpty).forEach { line ->
            val url = URL.find(line)?.value
            val id = url?.let(::videoId)
            val query = url?.let(::searchQuery)
            when {
                id != null || query != null -> {
                    val (title, artist) = split(described?.takeIf { it.isNotBlank() } ?: query.orEmpty())
                    if (id != null || title.isNotBlank()) songs += Song(title, artist, id)
                    described = null
                }

                url == null -> described = line.replace(NUMBERING, "")
            }
        }
        if (songs.isEmpty()) return null
        val name = NAME.find(text.lineSequence().first())?.groupValues?.get(1)?.takeIf { songs.size > 1 }
        return Shared(name, songs)
    }

    private fun describe(track: Track): String = if (track.artist.isBlank()) track.title else "${track.title}$DASH${track.artist}"

    private fun split(line: String): Pair<String, String> = line.substringBefore(DASH).trim() to
        line.substringAfter(DASH, "").trim()

    private fun videoId(url: String): String? {
        val match = VIDEO.find(url) ?: return null
        return match.groupValues[1].takeIf { it.length == VIDEO_ID_LENGTH }
    }

    private fun searchQuery(url: String): String? = SEARCH_QUERY.find(url)?.groupValues?.get(1)
        ?.let { java.net.URLDecoder.decode(it, Charsets.UTF_8.name()) }

    private const val WATCH = "https://music.youtube.com/watch?v="
    private const val SEARCH = "https://music.youtube.com/search?q="
    private const val DASH = " — "
    private const val MAX_SHARED = 200
    private const val VIDEO_ID_LENGTH = 11
    private val URL = Regex("""https?://\S+""")
    private val VIDEO = Regex("""(?:youtube\.com/(?:watch\?(?:\S*&)?v=|shorts/)|youtu\.be/)([A-Za-z0-9_-]{11})""")
    private val SEARCH_QUERY = Regex("""music\.youtube\.com/search\?q=([^&\s]+)""")
    private val NUMBERING = Regex("""^\d+\.\s+""")
    private val NAME = Regex("""^«(.+)»""")
}
