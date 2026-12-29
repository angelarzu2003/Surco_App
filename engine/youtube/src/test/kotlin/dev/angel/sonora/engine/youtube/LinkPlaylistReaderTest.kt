package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Los enlaces tal como los comparten YouTube Music y Spotify. */
class LinkPlaylistReaderTest {

    /** Lo que se le preguntó a la búsqueda de YouTube Music. */
    private val searches = mutableListOf<String>()

    /** Contesta por Spotify, con una lista de tres, y por YouTube Music, que no encuentra nada. */
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        if (request.url.encodedPath == "/youtubei/v1/search") {
            searches += Buffer().also { request.body?.writeTo(it) }.readUtf8()
        }
        val answer = if (request.url.host == "open.spotify.com") SPOTIFY_PAGE else "{}".padEnd(LONG_ANSWER)
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(answer.toResponseBody()).build()
    }.build()

    @Test
    fun `bringing a list up to date only searches for what is missing`() = runTest {
        val reader = LinkPlaylistReader(client, NewPipeProvider(client))
        val uno = testTrack(1, title = "Marea alta", artist = "Faros", durationMs = 201_000)
        // Se encontró por el título simplificado y sin el "feat.".
        val dos = testTrack(2, title = "Ruta", artist = "Faros", durationMs = 180_000)
        val tres = testTrack(3, title = "Costa norte", artist = "Velero", durationMs = 240_000)

        val upToDate = reader.read(SPOTIFY_LIST, have = listOf(uno, dos, tres)) { _, _ -> }
        assertEquals(3, upToDate.total)
        assertEquals("ya están todas: no se pregunta nada", emptyList<String>(), searches)

        runCatching { reader.read(SPOTIFY_LIST, have = listOf(uno, dos)) { _, _ -> } }
        assertTrue("se busca la que falta", searches.isNotEmpty())
        assertTrue("y ninguna otra: $searches", searches.all { "Costa norte" in it })
    }

    @Test
    fun `youtube and youtube music playlist links`() {
        assertEquals(
            "PLyHz0hpbtCCEuY0QMW-QtBS35AjvHNFM1",
            LinkPlaylistReader.youtubeListId("https://music.youtube.com/playlist?list=PLyHz0hpbtCCEuY0QMW-QtBS35AjvHNFM1&si=x1"),
        )
        assertEquals("PLabcdefghij", LinkPlaylistReader.youtubeListId("https://www.youtube.com/watch?v=abc&list=PLabcdefghij"))
        assertNull(LinkPlaylistReader.youtubeListId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(LinkPlaylistReader.youtubeListId("https://evil.example/playlist?list=PLabcdefghij"))
    }

    @Test
    fun `spotify playlist links`() {
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            LinkPlaylistReader.spotifyPlaylistId("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc"),
        )
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            LinkPlaylistReader.spotifyPlaylistId("https://open.spotify.com/intl-es/playlist/37i9dQZF1DXcBWIGoYBM5M"),
        )
        assertNull(LinkPlaylistReader.spotifyPlaylistId("https://open.spotify.com/track/2sFepQNyl1WjpROruP8bJ0"))
    }

    private companion object {
        const val SPOTIFY_LIST = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"

        /** NewPipe no da por buena una respuesta más corta que esto. */
        const val LONG_ANSWER = 600

        const val SPOTIFY_PAGE = """<script id="__NEXT_DATA__" type="application/json">
            {"props":{"pageProps":{"state":{"data":{"entity":{"name":"Viaje","trackList":[
            {"title":"Marea alta","subtitle":"Faros","duration":200000},
            {"title":"Ruta (feat. Velero) - Remastered 2011","subtitle":"Faros, Velero","duration":180000},
            {"title":"Costa norte","subtitle":"Velero","duration":240000}]}}}}}}</script>"""
    }
}
