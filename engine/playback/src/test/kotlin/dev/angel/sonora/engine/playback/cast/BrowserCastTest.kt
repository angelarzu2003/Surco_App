package dev.angel.sonora.engine.playback.cast

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class BrowserCastTest {

    private var clock = 1_000L
    private val renderer = BrowserRenderer { clock }

    private fun report(vararg pairs: Pair<String, String>): String = renderer.exchange(mapOf(*pairs))

    @Test
    fun `nobody plays until a page presses listen here, and it is announced once`() {
        var ready = 0
        renderer.onReady = { ready++ }
        assertThrows(IOException::class.java) { renderer.transportState() }

        val waiting = report("c" to "xbox")
        assertTrue(waiting.contains("\"owner\":false"))
        assertThrows(IOException::class.java) { renderer.transportState() }

        assertTrue(report("c" to "xbox", "r" to "1").contains("\"owner\":true"))
        report("c" to "xbox", "r" to "1")
        assertEquals(1, ready)
        assertEquals(BrowserRenderer.NO_MEDIA, renderer.transportState())
    }

    @Test
    fun `a page left open sees a new session each time the phone casts again`() {
        val session = Regex("\"session\":\"([0-9a-z]+)\"")
        val first = session.find(report("c" to "xbox", "r" to "1"))?.groupValues?.get(1)
        val again = session.find(report("c" to "xbox", "r" to "1"))?.groupValues?.get(1)
        val next = session.find(BrowserRenderer { clock }.exchange(mapOf("c" to "xbox", "r" to "1")))?.groupValues?.get(1)
        assertTrue(!first.isNullOrEmpty())
        assertEquals(first, again)
        assertTrue(first != next)
    }

    @Test
    fun `a new song is loading until the page takes it, then its state and position count`() {
        report("c" to "xbox", "r" to "1")
        renderer.setUri("http://1.2.3.4:8765/t/1.m4a", WebJson.song("Canción", "Artista", null, null, 200_000))
        renderer.play()
        assertEquals(BrowserRenderer.TRANSITIONING, renderer.transportState())
        assertEquals(DlnaRenderer.Position(0, 0), renderer.position())

        val answer = report("c" to "xbox", "r" to "1", "t" to "0", "s" to "PLAYING", "p" to "5000")
        assertTrue(answer.contains("\"track\":1"))
        assertTrue(answer.contains("\"play\":true"))
        assertTrue(answer.contains("\"url\":\"http://1.2.3.4:8765/t/1.m4a\""))
        // La página todavía tenía la canción 0: sigue cargando.
        assertEquals(BrowserRenderer.TRANSITIONING, renderer.transportState())

        report("c" to "xbox", "r" to "1", "t" to "1", "s" to "PLAYING", "p" to "12000", "d" to "200000")
        assertEquals("PLAYING", renderer.transportState())
        assertEquals(DlnaRenderer.Position(12_000, 200_000), renderer.position())

        // Un estado inventado no se toma.
        report("c" to "xbox", "r" to "1", "t" to "1", "s" to "<script>")
        assertEquals("PLAYING", renderer.transportState())
    }

    @Test
    fun `pause, seek, stop and volume reach the page`() {
        report("c" to "xbox", "r" to "1")
        renderer.setUri("http://x/1.m4a", "{}")
        renderer.play()
        renderer.pause()
        renderer.seek(42_000)
        renderer.setVolume(150)
        var answer = report("c" to "xbox", "r" to "1")
        assertTrue(answer.contains("\"play\":false"))
        assertTrue(answer.contains("\"seek\":1,\"seekMs\":42000"))
        assertTrue(answer.contains("\"volume\":100"))
        assertEquals(100, renderer.volume())
        renderer.stop()
        answer = report("c" to "xbox", "r" to "1")
        assertTrue(answer.contains("\"stopped\":true"))
        assertEquals("http://x/1.m4a", renderer.currentUri())
    }

    @Test
    fun `a second page waits while the first one answers and takes over when it goes quiet`() {
        report("c" to "xbox", "r" to "1")
        val other = report("c" to "tele", "r" to "1")
        assertTrue(other.contains("\"owner\":false"))
        assertTrue(other.contains("\"busy\":true"))

        clock += BrowserRenderer.ALIVE_MS + 1
        // La Xbox dejó de preguntar: ya no responde, y la tele puede tomar la música.
        assertThrows(IOException::class.java) { renderer.transportState() }
        assertTrue(report("c" to "tele", "r" to "1").contains("\"owner\":true"))
        assertTrue(report("c" to "xbox", "r" to "1").contains("\"owner\":false"))
    }

    @Test
    fun `json text is escaped so a title cannot break the page`() {
        assertEquals("\"a\\\"b\\\\c\\n\"", WebJson.string("a\"b\\c\n"))
        assertEquals("\"\\u003c/script\\u003e\"", WebJson.string("</script>"))
        assertEquals("\"\\u2028\"", WebJson.string("\u2028"))
        assertEquals("null", WebJson.string(null))
        assertEquals(
            "{\"title\":\"T\",\"artist\":\"A\",\"album\":null,\"cover\":\"http://c\",\"durationMs\":0}",
            WebJson.song("T", "A", null, "http://c", -5),
        )
        assertEquals(mapOf("c" to "a b", "s" to "PLAYING"), WebJson.query("c=a%20b&s=PLAYING&=x&p=%zz"))
    }

    @Test
    fun `the site answers only under its code and stops answering after many wrong codes`() {
        val site = WebCastSite("4821", { "<html>tele</html>".toByteArray() }, renderer)
        assertEquals("<html>tele</html>", String(site.handle("/4821/", emptyMap())!!.body))
        assertEquals("<html>tele</html>", String(site.handle("/4821", emptyMap())!!.body))
        assertTrue(String(site.handle("/4821/estado", mapOf("c" to "x"))!!.body).startsWith("{"))
        assertTrue(String(site.handle("/", emptyMap())!!.body).contains("Surco"))
        assertNull(site.handle("/4821/otra", emptyMap()))
        assertNull(site.handle("/favicon.ico", emptyMap()))

        repeat(WebCastSite.MAX_WRONG) { assertNull(site.handle("/${1000 + it}/", emptyMap())) }
        // Ya probaron demasiados: ni con el bueno.
        assertNull(site.handle("/4821/", emptyMap()))
    }

    @Test
    fun `the cast server serves the page, its state and the songs on the same address`() {
        val site = WebCastSite("4821", { "<html>tele</html>".toByteArray() }, renderer)
        val server = CastServer(site) { ByteArrayDataSource(ByteArray(300)) }
        server.start(InetAddress.getLoopbackAddress(), preferredPort = 0)
        try {
            val base = "http://127.0.0.1:${server.port}"
            val page = LanHttp.request("$base/4821/")
            assertEquals(200, page.code)
            assertEquals("text/html; charset=utf-8", page.headers["content-type"])
            assertEquals("no-store", page.headers["cache-control"])
            assertEquals("<html>tele</html>", page.body)

            val state = LanHttp.request("$base/4821/estado?c=xbox&r=1&s=STOPPED")
            assertEquals(200, state.code)
            assertTrue(state.body.contains("\"owner\":true"))

            val song = server.publish(
                "127.0.0.1",
                CastServer.Entry("audio/mp4") {
                    DataSpec.Builder().setUri("x://a").setPosition(it).build()
                },
                "m4a",
            )
            assertTrue(song.startsWith(base))
            val part = LanHttp.request(song, headers = mapOf("Range" to "bytes=100-"))
            assertEquals(206, part.code)
            assertEquals("200", part.headers["content-length"])

            assertEquals(404, LanHttp.request("$base/1111/").code)
            assertFalse(LanHttp.request("$base/").body.contains("tele"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a taken preferred port falls back to any free one`() {
        val first = CastServer { ByteArrayDataSource(ByteArray(1)) }
        first.start(InetAddress.getLoopbackAddress())
        val second = CastServer { ByteArrayDataSource(ByteArray(1)) }
        try {
            second.start(InetAddress.getLoopbackAddress(), preferredPort = first.port)
            assertTrue(second.port > 0)
            assertTrue(second.port != first.port)
        } finally {
            first.stop()
            second.stop()
        }
    }
}
