package dev.angel.sonora.engine.youtube

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cada URL de YouTube se pide con el agente del cliente que la firmó; si no, responde 403 y la canción no arranca. */
class NewPipeStreamHeadersTest {

    private val provider = NewPipeProvider(OkHttpClient())

    private fun agentFor(client: String) =
        provider.streamHeaders("https://rr1---sn-x.googlevideo.com/videoplayback?expire=1&c=$client&itag=251").getValue("User-Agent")

    @Test
    fun `mobile clients get their own app agent`() {
        assertTrue(agentFor("ANDROID").startsWith("com.google.android.youtube/"))
        assertTrue(agentFor("IOS").startsWith("com.google.ios.youtube/"))
        assertTrue(agentFor("VISIONOS").startsWith("com.google.visionos.youtube/"))
    }

    @Test
    fun `web player urls look like a browser on youtube com`() {
        val headers = provider.streamHeaders("https://rr1---sn-x.googlevideo.com/videoplayback?expire=1&c=WEB_REMIX&itag=251")
        assertTrue(headers.getValue("User-Agent").startsWith("Mozilla/5.0"))
        assertEquals("https://www.youtube.com", headers["Origin"])
        assertEquals("https://www.youtube.com", headers["Referer"])
    }

    @Test
    fun `urls outside youtube are left alone`() {
        assertTrue(youTubeStreamHeaders("https://api.audius.co/v1/tracks/x/stream").isEmpty())
        assertTrue(youTubeStreamHeaders("https://example.com/videoplayback?c=ANDROID").isEmpty())
    }
}
