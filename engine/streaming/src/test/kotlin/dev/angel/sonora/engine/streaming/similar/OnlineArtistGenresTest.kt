package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.testing.FakeNetworkStatus
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** El género de un artista en iTunes: solo el del artista con ese mismo nombre. */
class OnlineArtistGenresTest {

    private val server = MockWebServer()

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    private fun genres(online: Boolean = true) =
        OnlineArtistGenres(OkHttpClient(), StreamingConfig(itunesSearchUrl = server.url("/search").toString()), FakeNetworkStatus(online))

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun `the genre is the one of the artist with that name`() = runTest {
        answer(
            """{"results":[{"artistName":"Junior H Tributo","primaryGenreName":"Karaoke"},
                {"artistName":"Junior H","primaryGenreName":"Música Mexicana"}]}""",
        )
        assertEquals("Música Mexicana", genres().genreOf(" junior h "))
        assertEquals("musicArtist", server.takeRequest().url.queryParameter("entity"))
    }

    @Test
    fun `an unknown artist, a refusal, a strange page or no network give nothing`() = runTest {
        answer("""{"results":[{"artistName":"Otro","primaryGenreName":"Pop"}]}""")
        answer("", code = 403)
        answer("<html></html>")
        repeat(3) { assertNull(genres().genreOf("Junior H")) }
        assertNull(genres(online = false).genreOf("Junior H"))
        assertEquals(3, server.requestCount)
    }
}
