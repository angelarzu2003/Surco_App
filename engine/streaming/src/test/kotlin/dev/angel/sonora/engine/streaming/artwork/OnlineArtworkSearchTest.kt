package dev.angel.sonora.engine.streaming.artwork

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.SongMatch
import dev.angel.sonora.core.domain.repository.SongQuery
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/** Contrato con Deezer, iTunes y el oEmbed de YouTube (forma real de sus respuestas), y cómo se elige el resultado. */
class OnlineArtworkSearchTest {

    private val server = MockWebServer()
    private val settings = FakeSettingsRepository()
    private val asked = mutableListOf<String>()
    private var deezer = """{"data":[],"total":0}"""
    private var itunes = """{"resultCount":0,"results":[]}"""
    private var oembed: String? = null
    private var youtube: List<RemoteTrack> = emptyList()

    /** YouTube Music (Plan A) de mentira. */
    private val newPipe = object : SourceProvider {
        override val id = ProviderId.NEWPIPE
        override fun isEnabled(settings: StreamingSettings) = settings.youtubeEnabled
        override suspend fun search(query: String, limit: Int): List<RemoteTrack> = youtube.also { asked += "youtube $query" }
        override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> = emptyList()
    }

    private lateinit var search: OnlineArtworkSearch

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val body = when {
                    path.startsWith("/deezer") -> deezer.also { asked += "deezer ${request.url.queryParameter("q")}" }
                    path.startsWith("/itunes") -> itunes.also { asked += "itunes ${request.url.queryParameter("term")}" }
                    path.startsWith("/oembed") -> oembed ?: return MockResponse.Builder().code(404).build()
                    else -> return MockResponse.Builder().code(404).build()
                }
                return MockResponse.Builder().code(200).body(body).build()
            }
        }
        server.start()
        val config = StreamingConfig(
            deezerApiUrl = server.url("/deezer").toString(),
            itunesSearchUrl = server.url("/itunes").toString(),
            youtubeOembedUrl = server.url("/oembed").toString(),
        )
        search = OnlineArtworkSearch(OkHttpClient(), config, setOf(newPipe), CurrentSettings(settings, FakeDeviceIntegrity()))
    }

    @After
    fun tearDown() = server.close()

    private suspend fun identify(title: String, artist: String = "", durationMs: Long = 0) =
        search.identify(SongQuery(title, artist, "", durationMs))

    private fun deezerTrack(title: String, artist: String, seconds: Int, cover: String, rank: Int = 1000) =
        """{"title":"$title","duration":$seconds,"rank":$rank,"artist":{"name":"$artist"},"album":{"title":"Álbum","cover_big":"$cover"}}"""

    @Test
    fun `a messy file name is cleaned, searched and confirmed by artist`() = runTest {
        deezer = """{"data":[${deezerTrack("Judas (Remix)", "Lady Gaga", 250, "https://x/remix.jpg")},
            ${deezerTrack("Judas", "Lady Gaga", 249, "https://x/born-this-way.jpg")}],"total":2}"""
        val match = identify("y2mate.com - lady_gaga_judas_lyrics_sub_espanol", durationMs = 251_000)
        assertEquals(SongMatch("Judas", "Lady Gaga", "Álbum", "https://x/born-this-way.jpg", renameSuggested = true), match)
        assertEquals("deezer lady gaga judas", asked.first())
    }

    @Test
    fun `the youtube video id of a y2mate file tells the artist`() = runTest {
        // "steal away" lo cantan muchos: el canal del video dice cuál es.
        oembed = """{"title":"Steal Away","author_name":"JD McPherson - Topic","type":"video"}"""
        deezer = """{"data":[${deezerTrack("Steal Away", "Celtic Thunder", 190, "https://x/celtic.jpg")},
            ${deezerTrack("Steal Away", "JD McPherson", 185, "https://x/jd.jpg")}]}"""
        assertEquals("https://x/jd.jpg", identify("y2mate.com - steal_away_ZkxYknDjd64", durationMs = 188_300)?.artworkUrl)
        assertEquals("deezer JD McPherson Steal Away", asked.first())
    }

    @Test
    fun `a title alone is not enough when other artists have that song`() = runTest {
        settings.updateStreaming { it.copy(youtubeEnabled = false) }
        deezer = """{"data":[${deezerTrack("Steal Away", "Celtic Thunder", 190, "https://x/celtic.jpg", rank = 120_000)},
            ${deezerTrack("Steal Away", "JD McPherson", 185, "https://x/jd.jpg", rank = 90_000)}]}"""
        assertNull(identify("steal away", durationMs = 188_300))
    }

    @Test
    fun `a title alone is enough for the original, far more played than its covers`() = runTest {
        settings.updateStreaming { it.copy(youtubeEnabled = false) }
        deezer = """{"data":[${deezerTrack("Death of a Bachelor", "Panic! At the Disco", 203, "https://x/panic.jpg", rank = 531_424)},
            ${deezerTrack("Death of a Bachelor", "Midnite String Quartet", 205, "https://x/cover.jpg", rank = 54_172)}]}"""
        val match = identify("Deat-of.bachelor-", durationMs = 203_000)
        assertEquals("Panic! At the Disco", match?.artist)
        assertEquals("deezer Deat of bachelor", asked.first())
    }

    @Test
    fun `youtube music is asked when deezer has nothing, then itunes with a larger cover`() = runTest {
        youtube =
            listOf(
                RemoteTrack(TrackSource.YOUTUBE, "v", "Aftermath", "Caravan Palace", durationMs = 186_000, artworkUrl = "https://yt/cover"),
            )
        assertEquals("https://yt/cover", identify("caravan_palace_aftermath", durationMs = 186_600)?.artworkUrl)

        youtube = emptyList()
        asked.clear()
        itunes = """{"resultCount":1,"results":[{"trackName":"Persiana Americana","artistName":"Soda Stereo","collectionName":"Signos",
            "trackTimeMillis":291000,"artworkUrl100":"https://is1.mzstatic.com/image/thumb/a/100x100bb.jpg"}]}"""
        val match = identify("Soda Stereo - Persiana Americana (Official Video)", durationMs = 292_000)
        assertEquals("https://is1.mzstatic.com/image/thumb/a/1200x1200bb.jpg", match?.artworkUrl)
        assertEquals(
            listOf(
                "deezer Soda Stereo Persiana Americana",
                "youtube Soda Stereo Persiana Americana",
                "itunes Soda Stereo Persiana Americana",
            ),
            asked,
        )
    }

    @Test
    fun `a japanese name is searched in the japanese itunes store`() = runTest {
        settings.updateStreaming { it.copy(youtubeEnabled = false) }
        itunes =
            """{"results":[{"trackName":"いのちの食べ方","artistName":"Eve","trackTimeMillis":224000,"artworkUrl100":"https://is1/100x100bb.jpg"}]}"""
        assertEquals("Eve", identify("いのちの食べ方 - Eve MV(MP3_160K)_1", durationMs = 230_100)?.artist)
        val request = generateSequence { server.takeRequest() }.first { it.url.encodedPath.startsWith("/itunes") }
        assertEquals("JP", request.url.queryParameter("country"))
    }

    @Test
    fun `other versions and songs titled like the artist are rejected`() = runTest {
        settings.updateStreaming { it.copy(youtubeEnabled = false) }
        deezer = """{"data":[${deezerTrack("Aftermath (Paul-Marie Barbier Remix)", "Caravan Palace", 183, "https://x/remix.jpg")},
            ${deezerTrack("Eve", "Eve", 230, "https://x/eve.jpg")}]}"""
        assertNull(identify("caravan palace aftermath", durationMs = 186_600))
        assertNull(identify("いのちの食べ方 - Eve MV", durationMs = 230_000))
    }

    @Test
    fun `a duration too different is not the same song`() = runTest {
        settings.updateStreaming { it.copy(youtubeEnabled = false) }
        deezer = """{"data":[${deezerTrack("Rock DJ", "Robbie Williams", 255, "https://x/rock-dj.jpg")}]}"""
        assertEquals("Rock DJ", identify("robbie_williams_rock_dj", durationMs = 266_500)?.title) // video 11 s más largo
        assertNull(identify("robbie_williams_rock_dj", durationMs = 120_000))
    }

    @Test
    fun `when no catalog answers it is a failure, not a missing cover`() = runTest {
        settings.updateStreaming { it.copy(youtubeEnabled = false) }
        deezer = """{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}"""
        itunes = "<html>límite</html>"
        assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { identify("Lady Gaga - Judas") } }

        itunes = """{"resultCount":0,"results":[]}"""
        assertNull(identify("Lady Gaga - Judas"))
    }

    @Test
    fun `choosing by hand lists every catalog's results without duplicates`() = runTest {
        deezer = """{"data":[${deezerTrack("Yo Estoy Happy", "Barak", 200, "https://x/barak.jpg")},
            ${deezerTrack("Yo Estoy Happy", "Barak", 200, "https://x/barak2.jpg")}]}"""
        youtube = listOf(RemoteTrack(TrackSource.YOUTUBE, "v", "Japi", "Otro", durationMs = 1, artworkUrl = "https://yt/japi"))
        val choices = search.candidates("YO ESTOY JAPI", 10)
        assertEquals(listOf("Yo Estoy Happy", "Japi"), choices.map { it.title })
        assertEquals("deezer YO ESTOY JAPI", asked.first())
    }

    @Test
    fun `a messy file name suggests renaming even when tagged`() = runTest {
        settings.updateStreaming { it.copy(youtubeEnabled = false) }
        deezer = """{"data":[${deezerTrack("Despacito", "Luis Fonsi", 229, "https://x/vida.jpg")}]}"""
        assertEquals(true, search.identify(SongQuery("Despacito (Official Video)", "Luis Fonsi", "", 230_000))?.renameSuggested)
        assertEquals(false, search.identify(SongQuery("Despacito", "Luis Fonsi", "", 230_000))?.renameSuggested)
    }

    @Test
    fun `only images are downloaded`() = runTest {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = if (request.url.encodedPath == "/cover.jpg") {
                MockResponse.Builder().code(200).addHeader("Content-Type", "image/jpeg").body(okio.Buffer().write(jpeg)).build()
            } else {
                MockResponse.Builder().code(200).body("<html>no</html>").build()
            }
        }
        assertEquals(jpeg.toList(), search.download(server.url("/cover.jpg").toString()).toList())
        assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { search.download(server.url("/page").toString()) } }
    }
}
