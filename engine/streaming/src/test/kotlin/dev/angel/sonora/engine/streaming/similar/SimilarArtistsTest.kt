package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.engine.streaming.chain.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Contrato con MusicBrainz y ListenBrainz (forma real de las respuestas, oct. 2026). */
class SimilarArtistsTest {

    private val server = MockWebServer()
    private lateinit var config: StreamingConfig

    @Before
    fun setUp() {
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        config = StreamingConfig(musicBrainzApiUrl = "$base/ws/2", listenBrainzLabsUrl = base, musicBrainzMinInterval = Duration.ZERO)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(body: String) = server.enqueue(MockResponse.Builder().code(200).body(body).build())

    private fun source(online: Boolean = true) = ListenBrainzSimilarArtists(OkHttpClient(), config, FakeNetworkStatus(online), Clock { 0L })

    @Test
    fun `looks up the mbid and returns similar artists by score, then caches them`() = runTest {
        json("""{"created":"x","count":1,"artists":[{"id":"3f8a5e5b","name":"Soda Stereo","score":100}]}""")
        json(
            """[{"artist_mbid":"a","name":"Café Tacvba","score":645,"type":"Group"},
                {"artist_mbid":"b","name":"Gustavo Cerati","score":881,"type":"Person"}]""",
        )
        val source = source()

        assertEquals(listOf("Gustavo Cerati", "Café Tacvba"), source.similarTo("Soda Stereo", 5))
        val lookup = server.takeRequest()
        assertEquals("artist:\"Soda Stereo\"", lookup.url.queryParameter("query"))
        assertTrue(lookup.headers["User-Agent"]!!.startsWith("Surco"))
        assertEquals("3f8a5e5b", server.takeRequest().url.queryParameter("artist_mbids"))

        // Segunda vez: desde la memoria, sin red.
        assertEquals(listOf("Gustavo Cerati"), source.similarTo("soda stereo", 1))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `setting the clock back does not leave the search waiting`() = runTest {
        repeat(2) { json("""{"artists":[]}""") }
        var now = 1_700_000_000_000L
        val config = config.copy(musicBrainzMinInterval = 1.seconds)
        val source = ListenBrainzSimilarArtists(OkHttpClient(), config, FakeNetworkStatus(true), Clock { now })
        source.similarTo("Soda Stereo", 5)
        now = 0

        source.similarTo("Café Tacvba", 5)

        assertTrue("esperó ${testScheduler.currentTime} ms", testScheduler.currentTime <= 1_000)
    }

    @Test
    fun `a weak musicbrainz match or no network gives nothing`() = runTest {
        json("""{"artists":[{"id":"zzz","name":"Otro","score":40}]}""")
        assertTrue(source().similarTo("Desconocido", 5).isEmpty())
        assertEquals(1, server.requestCount)
        assertTrue(source(online = false).similarTo("Soda Stereo", 5).isEmpty())
        assertEquals(1, server.requestCount)
    }
}
