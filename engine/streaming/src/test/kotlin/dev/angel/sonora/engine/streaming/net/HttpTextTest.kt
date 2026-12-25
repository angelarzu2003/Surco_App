package dev.angel.sonora.engine.streaming.net

import java.io.IOException
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HttpTextTest {

    private fun response(text: String) = Response.Builder()
        .request(Request.Builder().url("https://example.com/").build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(text.toResponseBody())
        .build()

    @Test
    fun `a text that fits is read whole`() {
        assertEquals("canción", response("canción").limitedText(maxBytes = 8))
    }

    @Test
    fun `a server that never stops sending does not fill the memory`() {
        assertThrows(IOException::class.java) { response("canciones").limitedText(maxBytes = 8) }
    }
}
