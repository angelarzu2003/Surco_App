package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.engine.streaming.chain.Clock
import kotlin.time.Duration
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Contrato con Deezer (forma real de las respuestas, 23/12/2026) y su papel de respaldo de ListenBrainz. */
class DeezerSimilarArtistsTest {

    private val server = MockWebServer()
    private val asked = mutableListOf<String>()
    private var musicBrainz = MockResponse.Builder().code(503).build()
    private var search = """{"data":[{"id":7,"name":"Natanael Cano y amigos"},{"id":9,"name":"NATANAEL CANO"}],"total":2}"""
    private var related = """{"data":[{"id":1,"name":"Junior H"},{"id":2,"name":"Óscar Maydon"},{"id":3,"name":""}],"total":3}"""
    private lateinit var config: StreamingConfig

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                synchronized(asked) { asked += path }
                return when {
                    path.startsWith("/mb/") -> musicBrainz
                    path == "/dz/search/artist" -> json(search)
                    path == "/dz/artist/9/related" -> json(related)
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        config = StreamingConfig(
            deezerApiUrl = "$base/dz",
            musicBrainzApiUrl = "$base/mb",
            listenBrainzLabsUrl = "$base/lb",
            musicBrainzMinInterval = Duration.ZERO,
        )
    }

    @After
    fun tearDown() = server.close()

    private fun json(body: String) = MockResponse.Builder().code(200).body(body).build()

    private fun deezer(online: Boolean = true) = DeezerSimilarArtists(OkHttpClient(), config, FakeNetworkStatus(online))

    private fun combined() =
        CombinedSimilarArtists(ListenBrainzSimilarArtists(OkHttpClient(), config, FakeNetworkStatus(true), Clock { 0L }), deezer())

    @Test
    fun `asks for the artist with that very name, then for the related ones, and remembers them`() = runTest {
        val deezer = deezer()
        assertEquals(listOf("Junior H", "Óscar Maydon"), deezer.similarTo("Natanael Cano", 5))
        assertEquals(listOf("Junior H"), deezer.similarTo("natanael cano", 1))
        assertEquals(listOf("/dz/search/artist", "/dz/artist/9/related"), asked)
    }

    @Test
    fun `another artist's relatives are never used`() = runTest {
        search = """{"data":[{"id":9,"name":"Otro"}]}"""
        assertEquals(emptyList<String>(), deezer().similarTo("Natanael Cano", 5))
        assertEquals(listOf("/dz/search/artist"), asked)
    }

    /** Pasarse del límite no es "no tiene parecidos": se vuelve a preguntar. */
    @Test
    fun `a refusal is not remembered`() = runTest {
        val deezer = deezer()
        val good = search
        search = """{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}"""
        assertEquals(emptyList<String>(), deezer.similarTo("Natanael Cano", 5))
        search = good
        assertEquals(2, deezer.similarTo("Natanael Cano", 5).size)
    }

    @Test
    fun `without network nothing is asked`() = runTest {
        assertEquals(emptyList<String>(), deezer(online = false).similarTo("Natanael Cano", 5))
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `when musicbrainz is overloaded it tries once more and then deezer answers`() = runTest {
        assertEquals(listOf("Junior H", "Óscar Maydon"), combined().similarTo("Natanael Cano", 5))
        assertEquals(2, asked.count { it.startsWith("/mb/") })
    }

    /** El portal de un Wi-Fi público contesta 200 con una página. */
    @Test
    fun `a page instead of data does not break anything`() = runTest {
        musicBrainz = json("<html>Acepta las condiciones</html>")
        assertEquals(listOf("Junior H", "Óscar Maydon"), combined().similarTo("Natanael Cano", 5))
        search = "<html></html>"
        assertEquals(emptyList<String>(), deezer().similarTo("Natanael Cano", 5))
    }
}
