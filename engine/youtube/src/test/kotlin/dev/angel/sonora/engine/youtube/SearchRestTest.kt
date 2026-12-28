package dev.angel.sonora.engine.youtube

import java.io.IOException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.Request

class SearchRestTest {

    private var now = 0L
    private var network: Long? = 1
    private val rest = SearchRest({ network }, { now })

    @Test
    fun `after a refusal the searches rest a while, and then they are asked again`() {
        assertFalse(rest.isResting)
        rest.onAnswer(403)
        assertTrue(rest.isResting)
        now = SearchRest.REST_MS - 1
        assertTrue(rest.isResting)
        now = SearchRest.REST_MS
        assertFalse(rest.isResting)
    }

    @Test
    fun `another network does not wait, and an answer ends the rest`() {
        rest.onAnswer(429)
        network = 2
        assertFalse(rest.isResting)
        network = 1
        assertTrue(rest.isResting)
        rest.onAnswer(200)
        assertFalse(rest.isResting)
        rest.onAnswer(500) // una falla suya no es un rechazo
        assertFalse(rest.isResting)
    }

    @Test
    fun `only the search stops, playing goes on`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().code(403).body("<title>Sorry...</title>").build())
            server.enqueue(MockResponse.Builder().code(200).body("{}").build())
            server.start()
            // Las direcciones de YouTube, contestadas por el servidor de la prueba.
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val url = chain.request().url.newBuilder().scheme("http").host(server.hostName).port(server.port).build()
                chain.proceed(chain.request().newBuilder().url(url).build())
            }.build()
            val downloader = OkHttpNewPipeDownloader(client, rest)
            fun post(url: String) = downloader.execute(Request.newBuilder().post(url, "{}".toByteArray()).build()).responseCode()

            val search = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
            assertEquals(403, post(search))
            assertThrows(IOException::class.java) { post(search) }
            assertEquals("la búsqueda no salió", 1, server.requestCount)
            assertEquals(200, post("https://www.youtube.com/youtubei/v1/player?prettyPrint=false"))
        }
    }
}
