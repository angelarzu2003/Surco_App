package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** LRCLIB con sus respuestas reales (23/12/2026), sin red. */
class LrcLibProviderTest {

    private val asked = mutableListOf<String>()
    private val track = testTrack(1).copy(title = "Counting Stars", artist = "OneRepublic", album = "", durationMs = 257_000)

    private val provider = LrcLibProvider(
        OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            asked += url.encodedPath
            val seconds = url.queryParameter("duration")?.toInt()
            val (code, body) = when {
                url.encodedPath == "/api/search" ->
                    200 to """[
                    {"trackName":"Counting Stars","artistName":"Otra banda","duration":257.0,"syncedLyrics":"[00:01.00]De otra"},
                    {"trackName":"Counting Stars","artistName":"OneRepublic","duration":257.0,"syncedLyrics":"[00:01.00]Lately"}]"""

                seconds == null || seconds !in 1..3600 -> 400 to """{"message":"duration: must be between 1 and 3600"}"""

                seconds == 257 ->
                    200 to
                        """{"trackName":"Counting Stars","artistName":"OneRepublic","duration":257.0,"plainLyrics":"Exacta"}"""

                else -> 404 to """{"message":"Failed to find specified track"}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build(),
    )

    @Test
    fun `the exact song is asked first`() = runTest {
        assertEquals("Exacta", provider.find(track)?.plain)
        assertEquals(listOf("/api/get"), asked)
    }

    /** Las canciones en línea de Inicio llegan sin duración: antes LRCLIB contestaba 400 y ya no se buscaba. */
    @Test
    fun `without a length, or longer than an hour, it goes straight to the search`() = runTest {
        assertEquals("[00:01.00]Lately", provider.find(track.copy(durationMs = 0))?.syncedLrc)
        assertNull(provider.find(track.copy(durationMs = 4_000_000)))
        assertEquals(listOf("/api/search", "/api/search"), asked)
    }

    @Test
    fun `another length is searched and only the same song is taken`() = runTest {
        assertEquals("[00:01.00]Lately", provider.find(track.copy(durationMs = 258_500))?.syncedLrc)
        assertEquals(listOf("/api/get", "/api/search"), asked)
    }
}
