package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Contrato con Last.fm `artist.getSimilar` (forma real de la respuesta) y su uso como respaldo de ListenBrainz. */
class LastFmSimilarArtistsTest {

    private val server = MockWebServer()
    private val settings = FakeSettingsRepository()
    private lateinit var config: StreamingConfig

    @Before
    fun setUp() {
        server.start()
        config = StreamingConfig(lastFmApiUrl = server.url("/2.0/").toString())
    }

    @After
    fun tearDown() = server.close()

    private fun lastFm() =
        LastFmSimilarArtists(OkHttpClient(), config, CurrentSettings(settings, FakeDeviceIntegrity()), FakeNetworkStatus(true))

    private fun withKey(key: String) {
        settings.current.value = AppSettings(streaming = StreamingSettings(lastFmApiKey = key))
    }

    @Test
    fun `without a key nothing is asked`() = runTest {
        assertEquals(emptyList<String>(), lastFm().similarTo("Soda Stereo", 5))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `the key built into the app is used when the user has none, and the user's own wins`() = runTest {
        config = config.copy(lastFmBuiltInKey = "sonora-key")
        repeat(2) { server.enqueue(MockResponse.Builder().code(200).body("""{"similarartists":{"artist":[]}}""").build()) }
        lastFm().similarTo("Caifanes", 3)
        assertEquals("sonora-key", server.takeRequest().url.queryParameter("api_key"))
        withKey("abc123")
        lastFm().similarTo("Caifanes", 3)
        assertEquals("abc123", server.takeRequest().url.queryParameter("api_key"))
    }

    @Test
    fun `asks with the key and orders by match`() = runTest {
        withKey("abc123")
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"similarartists":{"artist":[
                    {"name":"Café Tacvba","match":"0.61"},{"name":"Gustavo Cerati","match":"1"},{"name":"","match":"0.9"}
                ],"@attr":{"artist":"Soda Stereo"}}}""",
            ).build(),
        )
        assertEquals(listOf("Gustavo Cerati", "Café Tacvba"), lastFm().similarTo("Soda Stereo", 5))
        val request = server.takeRequest()
        assertEquals("artist.getsimilar", request.url.queryParameter("method"))
        assertEquals("abc123", request.url.queryParameter("api_key"))
    }

    @Test
    fun `listenbrainz goes first and last fm only fills the gaps`() = runTest {
        withKey("abc123")
        server.enqueue(MockResponse.Builder().code(200).body("""{"similarartists":{"artist":[{"name":"Zoé","match":"1"}]}}""").build())
        val empty = object : SimilarArtistsSource {
            override suspend fun similarTo(artist: String, limit: Int) = emptyList<String>()
        }
        val listenBrainz = ListenBrainzSimilarArtists(OkHttpClient(), config, FakeNetworkStatus(false), Clock { 0L })
        val combined = CombinedSimilarArtists(listenBrainz, lastFm())
        assertEquals(emptyList<String>(), empty.similarTo("x", 1))
        assertEquals(listOf("Zoé"), combined.similarTo("Caifanes", 3))
    }
}
