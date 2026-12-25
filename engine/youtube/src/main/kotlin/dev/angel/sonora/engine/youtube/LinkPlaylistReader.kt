package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.LinkedPlaylist
import dev.angel.sonora.core.domain.repository.PlaylistLinkReader
import dev.angel.sonora.core.domain.repository.SongFinder
import dev.angel.sonora.engine.streaming.chain.TrackMatcher
import dev.angel.sonora.engine.streaming.net.get
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Listas de otras apps desde su enlace:
 * - **YouTube y YouTube Music** (`…/playlist?list=…`): se leen con NewPipe y sus canciones ya son de YouTube.
 * - **Spotify** (`open.spotify.com/playlist/…`): su página pública para insertar trae nombre, artista y duración de cada
 *   canción (sin cuenta ni clave). Cada una se busca en YouTube Music y se acepta si título, artista y duración
 *   coinciden; las que no, se omiten.
 */
@Singleton
class LinkPlaylistReader @Inject constructor(private val client: OkHttpClient, private val newPipe: NewPipeProvider) :
    PlaylistLinkReader,
    SongFinder {

    override fun supports(link: String): Boolean = youtubeListId(link) != null || spotifyPlaylistId(link) != null

    override suspend fun read(link: String, onProgress: suspend (done: Int, total: Int) -> Unit): LinkedPlaylist {
        youtubeListId(link)?.let { return readYouTube(it, onProgress) }
        spotifyPlaylistId(link)?.let { return readSpotify(it, onProgress) }
        throw IOException("No es un enlace de lista de YouTube ni de Spotify")
    }

    private suspend fun readYouTube(listId: String, onProgress: suspend (Int, Int) -> Unit): LinkedPlaylist = newPipe.blocking {
        val url = "$YOUTUBE_PLAYLIST$listId"
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, url)
        val items = info.relatedItems.toMutableList()
        var next: Page? = info.nextPage
        while (Page.isValid(next) && items.size < MAX_TRACKS) {
            val page = PlaylistInfo.getMoreItems(ServiceList.YouTube, url, next)
            items += page.items
            // Una página vacía que promete otra daría vueltas sin fin.
            next = page.nextPage.takeIf { page.items.isNotEmpty() }
        }
        val tracks = with(newPipe) { items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toRemote() } }.take(MAX_TRACKS)
        LinkedPlaylist(name = info.name.orEmpty(), found = tracks, total = tracks.size)
    }.also { onProgress(it.total, it.total) }

    private suspend fun readSpotify(playlistId: String, onProgress: suspend (Int, Int) -> Unit): LinkedPlaylist {
        val html = client.get("$SPOTIFY_EMBED$playlistId".toHttpUrl(), mapOf("User-Agent" to BROWSER_AGENT))
        // Los datos de la lista van como JSON dentro de la página.
        val entity = NEXT_DATA.find(html)?.groupValues?.get(1)
            ?.let { Json.parseToJsonElement(it).jsonObject.path("props", "pageProps", "state", "data", "entity") }
            ?: throw IOException("Spotify no entregó la lista")
        val name = entity["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val wanted = entity["trackList"]?.jsonArray.orEmpty().mapNotNull { item ->
            val track = item as? JsonObject ?: return@mapNotNull null
            val title = track["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            // "KAROL G, Judeline, rusowsky" (con espacios que no separan).
            val artist = track["subtitle"]?.jsonPrimitive?.contentOrNull.orEmpty().replace(' ', ' ')
            RemoteTrack(TrackSource.YOUTUBE, "", title, artist, durationMs = track["duration"]?.jsonPrimitive?.longOrNull ?: 0)
        }.take(MAX_TRACKS)
        if (wanted.isEmpty()) throw IOException("La lista de Spotify está vacía o es privada")
        return LinkedPlaylist(name = name, found = findAll(wanted, onProgress), total = wanted.size)
    }

    /** Una búsqueda que falla deja fuera solo esa canción; si YouTube no contesta a ninguna, el que falla es el enlace. */
    private suspend fun findAll(wanted: List<RemoteTrack>, onProgress: suspend (Int, Int) -> Unit): List<RemoteTrack> {
        val found = mutableListOf<RemoteTrack>()
        var failedInARow = 0
        for ((index, reference) in wanted.withIndex()) {
            try {
                findOnYouTubeMusic(reference)?.let(found::add)
                failedInARow = 0
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.PLAYLIST_LINK, e)
                failedInARow++
                // Si dejó de contestar, insistir con cientos de canciones más solo alarga el bloqueo.
                val last = index == wanted.lastIndex || failedInARow >= GIVE_UP_AFTER
                if (last && found.isEmpty()) throw IOException("YouTube no contestó a las búsquedas", e)
                if (last) break
            }
            onProgress(index + 1, wanted.size)
        }
        return found
    }

    /** Para "Importar de otra app": la misma búsqueda que con las listas de Spotify. */
    override suspend fun find(title: String, artist: String, durationMs: Long): RemoteTrack? =
        findOnYouTubeMusic(RemoteTrack(TrackSource.YOUTUBE, "", title, artist, durationMs = durationMs))

    /**
     * Título y canal de un video por su ID, con el oEmbed público de YouTube (una petición liviana, sin clave). El canal
     * automático de YouTube Music ("Artista - Topic") queda como "Artista".
     */
    override suspend fun describe(youtubeId: String): RemoteTrack? {
        if (!YOUTUBE_VIDEO_ID.matches(youtubeId)) return null
        val url = OEMBED.toHttpUrl().newBuilder()
            .addQueryParameter("url", "https://www.youtube.com/watch?v=$youtubeId")
            .addQueryParameter("format", "json")
            .build()
        val body = try {
            client.get(url)
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Video borrado o privado (oEmbed responde 401/404), o sin red: esa canción queda fuera.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.PLAYLIST_LINK, e)
            return null
        }
        val o = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val title = o["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val channel = o["author_name"]?.jsonPrimitive?.contentOrNull.orEmpty().removeSuffix(" - Topic").trim()
        val artwork = o["thumbnail_url"]?.jsonPrimitive?.contentOrNull
        return RemoteTrack(TrackSource.YOUTUBE, youtubeId, title, channel, durationMs = 0, artworkUrl = artwork)
    }

    /**
     * La misma canción en YouTube Music: título, artista y duración parecidos; si no, título y duración casi exacta. Si
     * no aparece, se busca otra vez con el título simplificado ("Canción (feat. X) - Remastered 2011" → "Canción").
     */
    private suspend fun findOnYouTubeMusic(reference: RemoteTrack): RemoteTrack? {
        val mainArtist = reference.artist.substringBefore(',').trim()
        val simple = reference.title.substringBefore(" (").substringBefore(" - ").substringBefore(" [").trim()
        return find(reference, "$mainArtist ${reference.title}")
            ?: simple.takeIf { it.isNotBlank() && it != reference.title }?.let { find(reference.copy(title = it), "$mainArtist $it") }
    }

    private suspend fun find(reference: RemoteTrack, query: String): RemoteTrack? {
        val results = newPipe.search(query, SEARCH_RESULTS)
        return results.firstOrNull { TrackMatcher.sameSong(reference, it.title, it.artist, it.durationMs, DURATION_TOLERANCE_MS) }
            ?: results.firstOrNull { TrackMatcher.sameSong(reference.copy(artist = ""), it.title, it.artist, it.durationMs, EXACT_MS) }
    }

    private fun JsonObject.path(vararg keys: String): JsonObject? =
        keys.fold(this as JsonObject?) { node, key -> node?.get(key) as? JsonObject }

    companion object {
        private const val YOUTUBE_PLAYLIST = "https://www.youtube.com/playlist?list="
        private const val SPOTIFY_EMBED = "https://open.spotify.com/embed/playlist/"
        private const val OEMBED = "https://www.youtube.com/oembed"
        private val YOUTUBE_VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
        private const val BROWSER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
        private val NEXT_DATA = Regex("""<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
        private val YOUTUBE_HOSTS = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")
        private val SPOTIFY_ID = Regex("^/(?:intl-[a-z]{2}/)?(?:embed/)?playlist/([A-Za-z0-9]{10,40})")
        private const val MAX_TRACKS = 500
        private const val GIVE_UP_AFTER = 12
        private const val SEARCH_RESULTS = 5
        private const val DURATION_TOLERANCE_MS = 6_000L
        private const val EXACT_MS = 2_500L

        /** "https://music.youtube.com/playlist?list=PL…&si=…" → "PL…". */
        fun youtubeListId(link: String): String? {
            val url = link.trim().toHttpUrlOrNull() ?: return null
            if (url.host !in YOUTUBE_HOSTS) return null
            return url.queryParameter("list")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{10,}")) }
        }

        /** "https://open.spotify.com/playlist/37i9…?si=…" → "37i9…". */
        fun spotifyPlaylistId(link: String): String? {
            val url = link.trim().toHttpUrlOrNull() ?: return null
            if (url.host != "open.spotify.com") return null
            return SPOTIFY_ID.find(url.encodedPath)?.groupValues?.get(1)
        }
    }
}
