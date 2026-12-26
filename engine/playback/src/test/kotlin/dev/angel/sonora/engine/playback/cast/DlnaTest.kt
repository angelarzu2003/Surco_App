package dev.angel.sonora.engine.playback.cast

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamCandidate
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.Locale
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class DlnaTest {

    @Test
    fun `reads the renderer description and drives it with SOAP`() {
        val actions = Collections.synchronizedList(mutableListOf<String>())
        FakeRenderer(actions).use { renderer ->
            val (dlna, host) = DlnaRenderer.describe("http://127.0.0.1:${renderer.port}/desc.xml")!!
            assertEquals("Xbox de la sala", dlna.device.name)
            assertEquals("Xbox One", dlna.device.model)
            assertEquals("127.0.0.1", host)

            val song = "http://127.0.0.1:1/a.m4a"
            dlna.setUri(song, DlnaRenderer.didl(song, "audio/mp4", "Canción & más", "Artista", null, null))
            dlna.play()
            assertEquals("PLAYING", dlna.transportState())
            assertEquals(DlnaRenderer.Position(positionMs = 83_000, durationMs = 215_500), dlna.position())

            assertEquals(listOf("SetAVTransportURI", "Play", "GetTransportInfo", "GetPositionInfo"), actions)

            // Volumen por RenderingControl y la dirección para recordarlo.
            assertTrue(dlna.hasVolume)
            assertEquals(37, dlna.volume())
            dlna.setVolume(41)
            assertTrue(renderer.bodies.last().contains("<DesiredVolume>41</DesiredVolume>"))
            assertEquals("http://127.0.0.1:${renderer.port}/desc.xml", dlna.location)
            // El título va escapado dos veces: dentro del DIDL y del sobre SOAP.
            assertTrue(renderer.bodies.first().contains("Canción &amp;amp; más"))
        }
    }

    @Test
    fun `serves the song with ranges only under its secret path`() {
        val bytes = ByteArray(1000) { it.toByte() }
        val server = CastServer { ByteArrayDataSource(bytes) }
        server.start(InetAddress.getLoopbackAddress())
        try {
            val entry = CastServer.Entry("audio/mp4") { DataSpec.Builder().setUri("x://song").setPosition(it).build() }
            val url = server.publish("127.0.0.1", entry, "m4a")
            val full = LanHttp.request(url)
            assertEquals(200, full.code)
            assertEquals("1000", full.headers["content-length"])
            assertEquals("audio/mp4", full.headers["content-type"])

            val part = LanHttp.request(url, headers = mapOf("Range" to "bytes=900-"))
            assertEquals(206, part.code)
            assertEquals("bytes 900-999/1000", part.headers["content-range"])
            assertEquals("100", part.headers["content-length"])

            // "Los últimos 100" se contestaba con los primeros: ahora va el archivo entero.
            val last = LanHttp.request(url, headers = mapOf("Range" to "bytes=-100"))
            assertEquals(200, last.code)
            assertEquals("1000", last.headers["content-length"])

            val head = LanHttp.request(url, method = "HEAD")
            assertEquals(200, head.code)

            assertEquals(404, LanHttp.request("http://127.0.0.1:${server.port}/otro/1.m4a").code)
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a cover is served as a dlna image, the song as a stream`() {
        val server = CastServer { ByteArrayDataSource(ByteArray(100)) }
        server.start(InetAddress.getLoopbackAddress())
        try {
            val spec = { at: Long -> DataSpec.Builder().setUri("x://a").setPosition(at).build() }
            val cover = LanHttp.request(
                server.publish("127.0.0.1", CastServer.Entry("image/jpeg", imageProfile = "JPEG_TN", spec = spec), "jpg"),
            )
            assertEquals("Interactive", cover.headers["transfermode.dlna.org"])
            assertTrue(cover.headers["contentfeatures.dlna.org"].orEmpty().startsWith("DLNA.ORG_PN=JPEG_TN;"))

            val song = LanHttp.request(server.publish("127.0.0.1", CastServer.Entry("audio/wav", spec = spec), "wav"))
            assertEquals("Streaming", song.headers["transfermode.dlna.org"])
        } finally {
            server.stop()
        }
    }

    @Test
    fun `the song data lists the small cover first and the large one after`() {
        val didl = DlnaRenderer.didl(
            "http://h/1.wav",
            "audio/wav",
            "Canción",
            "Artista",
            null,
            "http://h/2.jpg",
            largeArtworkUrl = "http://h/3.jpg",
        )
        val small = didl.indexOf("<upnp:albumArtURI dlna:profileID=\"JPEG_TN\">http://h/2.jpg</upnp:albumArtURI>")
        val large = didl.indexOf("<upnp:albumArtURI dlna:profileID=\"JPEG_SM\">http://h/3.jpg</upnp:albumArtURI>")
        assertTrue(didl, small in 0 until large)
    }

    @Test
    fun `covers keep their shape within the dlna sizes and big photos are read smaller`() {
        assertEquals(160 to 90, ArtworkSizes.fit(1280, 720, 160, 160))
        assertEquals(480 to 480, ArtworkSizes.fit(544, 544, 640, 480))
        assertEquals(100 to 100, ArtworkSizes.fit(100, 100, 160, 160))
        assertEquals(4, ArtworkSizes.sampleSize(3000, 3000, 640, 480))
        assertEquals(1, ArtworkSizes.sampleSize(544, 544, 640, 480))
    }

    @Test
    fun `the cast server listens only on the address it was given`() {
        val server = CastServer { ByteArrayDataSource(ByteArray(1)) }
        server.start(InetAddress.getLoopbackAddress())
        try {
            assertEquals(InetAddress.getLoopbackAddress(), server.boundAddress)
        } finally {
            server.stop()
        }
        // Parar sin haber arrancado tampoco falla.
        CastServer { ByteArrayDataSource(ByteArray(1)) }.stop()
    }

    @Test
    fun `beyond the client limit a connection is closed at once and service resumes when one frees up`() {
        val bytes = ByteArray(10) { it.toByte() }
        val server = CastServer { ByteArrayDataSource(bytes) }
        server.start(InetAddress.getLoopbackAddress())
        val idle = mutableListOf<Socket>()
        try {
            val entry = CastServer.Entry("audio/mp4") { DataSpec.Builder().setUri("x://song").setPosition(it).build() }
            val url = server.publish("127.0.0.1", entry, "m4a")
            // Conexiones que no mandan nada: cada una ocupa un trabajador hasta que se cierra.
            repeat(CastServer.MAX_CLIENTS) { idle += Socket("127.0.0.1", server.port) }
            Thread.sleep(SETTLE_MS)

            Socket("127.0.0.1", server.port).use { extra ->
                extra.soTimeout = 2_000
                assertEquals(-1, extra.getInputStream().read())
            }

            idle.removeAt(0).close()
            // El trabajador se libera al notar el cierre: se reintenta hasta que vuelva a atender.
            val deadline = System.currentTimeMillis() + 3_000
            var code = 0
            while (code != 200 && System.currentTimeMillis() < deadline) {
                code = runCatching { LanHttp.request(url).code }.getOrDefault(0)
                if (code != 200) Thread.sleep(SETTLE_MS)
            }
            assertEquals(200, code)
        } finally {
            idle.forEach { it.close() }
            server.stop()
        }
    }

    @Test
    fun `times, ranges and formats the device understands`() {
        assertEquals(3_723_000L, DlnaRenderer.parseTime("1:02:03"))
        assertEquals(1_500L, DlnaRenderer.parseTime("0:00:01.500"))
        assertEquals(0L, DlnaRenderer.parseTime("NOT_IMPLEMENTED"))
        assertEquals("1:02:03", DlnaRenderer.formatTime(3_723_000))
        assertEquals(0L to null, CastServer.parseRange(null))
        assertEquals(100L to 199L, CastServer.parseRange("bytes=100-199"))

        fun candidate(mime: String) = StreamCandidate(ProviderId.NEWPIPE, "https://x", mime)
        assertTrue(DlnaCastController.playableOnDevice(candidate("audio/mp4; codecs=\"mp4a.40.2\"")))
        assertTrue(DlnaCastController.playableOnDevice(candidate("audio/mpeg")))
        assertFalse(DlnaCastController.playableOnDevice(candidate("audio/webm; codecs=\"opus\"")))
        assertEquals("audio/mp4", DlnaCastController.cleanMime("audio/mp4; codecs=\"mp4a.40.2\""))
        assertEquals("http://h/x.mp3", Ssdp.location("HTTP/1.1 200 OK\r\nLOCATION: http://h/x.mp3\r\nST: x\r\n"))
    }

    @Test
    fun `the song data carries its duration so the xbox can show and start it`() {
        val didl = DlnaRenderer.didl("http://h/1.m4a", "audio/mp4", "Canción", "Artista", null, null, durationMs = 240_000)
        assertTrue(didl, "duration=\"0:04:00.000\"" in didl)
        assertTrue("<dc:title>Canción</dc:title>" in didl)
        // Sin duración conocida no se inventa una.
        assertFalse("duration=" in DlnaRenderer.didl("http://h/1.m4a", "audio/mp4", "C", "A", null, null))
    }

    @Test
    fun `a malformed location is an IOException, not a crash`() {
        assertThrows(IOException::class.java) { LanHttp.request("http://192.168.1.9:80/desc xml") }
        assertThrows(IOException::class.java) { LanHttp.request("http://[bad/desc.xml") }
        assertThrows(IOException::class.java) { DlnaRenderer.describe("http://[bad/desc.xml") }
    }

    @Test
    fun `a negative content length is an IOException`() {
        RawServer("HTTP/1.1 200 OK\r\nContent-Length: -1\r\n\r\n").use { server ->
            assertThrows(IOException::class.java) { LanHttp.request("http://127.0.0.1:${server.port}/") }
        }
    }

    @Test
    fun `a huge content length is an IOException`() {
        RawServer("HTTP/1.1 200 OK\r\nContent-Length: 99999999\r\n\r\n").use { server ->
            assertThrows(IOException::class.java) { LanHttp.request("http://127.0.0.1:${server.port}/") }
        }
    }

    @Test
    fun `too many headers is an IOException`() {
        val headers = (1..200).joinToString("") { "X-Cabecera-$it: a\r\n" }
        RawServer("HTTP/1.1 200 OK\r\n$headers\r\n").use { server ->
            assertThrows(IOException::class.java) { LanHttp.request("http://127.0.0.1:${server.port}/") }
        }
    }

    @Test
    fun `a chunked answer over the size limit is an IOException`() {
        // 300 trozos de 4 KB: cada uno es chico, pero juntos pasan de 1 MB.
        val chunk = "1000\r\n" + "a".repeat(4096) + "\r\n"
        RawServer("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n" + chunk.repeat(300) + "0\r\n\r\n").use { server ->
            assertThrows(IOException::class.java) { LanHttp.request("http://127.0.0.1:${server.port}/") }
        }
    }

    @Test
    fun `only private addresses that match the sender are trusted`() {
        val xbox = InetAddress.getByName("192.168.1.20")
        assertTrue(Ssdp.trustedLocation("http://192.168.1.20:2869/x", xbox))
        assertFalse("otro remitente", Ssdp.trustedLocation("http://192.168.1.20:2869/x", InetAddress.getByName("192.168.1.21")))
        assertFalse("nombre en vez de IP", Ssdp.trustedLocation("http://xbox.local/x", xbox))
        assertFalse("IP pública", Ssdp.trustedLocation("http://8.8.8.8/x", InetAddress.getByName("8.8.8.8")))
        assertFalse("loopback", Ssdp.trustedLocation("http://127.0.0.1/x", InetAddress.getLoopbackAddress()))
        assertFalse("otro esquema", Ssdp.trustedLocation("https://192.168.1.20/x", xbox))
        assertFalse("mal escrita", Ssdp.trustedLocation("http://[bad/x", xbox))
        // La última usada (sin remitente): basta con que sea privada.
        assertTrue(Ssdp.trustedLocation("http://10.0.0.5:2869/desc.xml", sender = null))
        assertFalse(Ssdp.trustedLocation("http://8.8.8.8/desc.xml", sender = null))
    }

    @Test
    fun `a control url pointing to another host means the device is not used`() {
        val xml = FakeRenderer.DESCRIPTION.replace("<controlURL>control/avt</controlURL>", "<controlURL>http://10.0.0.99/avt</controlURL>")
        val bytes = xml.toByteArray(Charsets.UTF_8)
        RawServer("HTTP/1.1 200 OK\r\nContent-Type: text/xml\r\nContent-Length: ${bytes.size}\r\n\r\n$xml").use { server ->
            assertNull(DlnaRenderer.describe("http://127.0.0.1:${server.port}/desc.xml"))
        }
    }

    @Test
    fun `tags are read with or without prefix and with attributes`() {
        val xml = "<s:Envelope><s:Body><u:R xmlns:u=\"x\"><CurrentVolume a=\"1\" >37</CurrentVolume ></u:R>" +
            "<serviceType>t</serviceType><service id=\"1\"><a>1</a></service><ns-2:service>\n<a>2</a></ns-2:service></s:Body></s:Envelope>"
        assertEquals("37", DlnaRenderer.tag(xml, "CurrentVolume"))
        assertEquals("t", DlnaRenderer.tag(xml, "serviceType"))
        assertEquals(listOf("<a>1</a>", "\n<a>2</a>"), DlnaRenderer.blocks(xml, "service"))
        assertNull(DlnaRenderer.tag(xml, "friendlyName"))
    }

    @Test
    fun `hostile xml is read in linear time`() {
        val inputs = listOf(
            "<service ".repeat(256 * 1024 / 9),
            "</service>".repeat(256 * 1024 / 10),
            "<service>".repeat(256 * 1024 / 9) + "</service>",
            "<s:service x=\"".repeat(256 * 1024 / 15),
        )
        inputs.forEach { xml ->
            val start = System.nanoTime()
            DlnaRenderer.blocks(xml, "service")
            DlnaRenderer.tag(xml, "friendlyName")
            val ms = (System.nanoTime() - start) / 1_000_000
            assertTrue("tardó $ms ms", ms < 1_000)
        }
    }

    /** Responde siempre lo mismo sin mirar la petición: un aparato mal hecho o con malas intenciones. */
    private class RawServer(reply: String) : AutoCloseable {
        private val socket = ServerSocket(0)
        private val bytes = reply.toByteArray(Charsets.ISO_8859_1)
        val port: Int = socket.localPort

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: IOException) {
                        break
                    }
                    // El cliente puede cortar antes de leerlo todo (justo lo que se prueba): no es una falla. La petición se lee
                    // al final: al cerrar con algo sin leer, Windows corta la conexión y a veces la respuesta no llega.
                    client.use {
                        runCatching {
                            it.getOutputStream().write(bytes)
                            it.shutdownOutput()
                            it.getInputStream().readBytes()
                        }
                    }
                }
            }
        }

        override fun close() = socket.close()
    }

    /** Un reproductor DLNA mínimo: su descripción y respuestas SOAP como las de una Xbox. */
    private class FakeRenderer(private val actions: MutableList<String>) : AutoCloseable {
        private val socket = ServerSocket(0)
        val port: Int = socket.localPort
        val bodies: MutableList<String> = Collections.synchronizedList(mutableListOf())

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: java.io.IOException) {
                        break
                    }
                    client.use { serve(it) }
                }
            }
        }

        private fun serve(client: java.net.Socket) {
            val input = client.getInputStream()
            val request = LanHttp.readLine(input).orEmpty()
            var length = 0
            var action = ""
            while (true) {
                val line = LanHttp.readLine(input) ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
                if (line.startsWith("SOAPACTION:", true)) action = line.substringAfter('#').trim('"', ' ')
            }
            val body = String(input.readNBytes(length), Charsets.UTF_8)
            val reply = if (request.startsWith("GET /desc.xml")) {
                DESCRIPTION
            } else {
                actions += action
                bodies += body
                when (action) {
                    "GetTransportInfo" -> soap(action, "<CurrentTransportState>PLAYING</CurrentTransportState>")
                    "GetPositionInfo" -> soap(action, "<TrackDuration>0:03:35.500</TrackDuration><RelTime>0:01:23</RelTime>")
                    "GetVolume" -> soap(action, "<CurrentVolume>37</CurrentVolume>")
                    else -> soap(action, "")
                }
            }
            val bytes = reply.toByteArray(Charsets.UTF_8)
            val head = "HTTP/1.1 200 OK\r\nContent-Type: text/xml\r\nContent-Length: ${bytes.size}\r\n\r\n"
            client.getOutputStream().write(head.toByteArray() + bytes)
        }

        private fun soap(action: String, args: String): String {
            val service = "urn:schemas-upnp-org:service:AVTransport:1"
            return "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>" +
                "<u:${action}Response xmlns:u=\"$service\">$args</u:${action}Response></s:Body></s:Envelope>"
        }

        override fun close() = socket.close()

        companion object {
            const val DESCRIPTION = """<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0"><device>
<deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
<friendlyName>Xbox de la sala</friendlyName><modelName>Xbox One</modelName><UDN>uuid:1234</UDN>
<serviceList>
<service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/rc</controlURL></service>
<service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>control/avt</controlURL></service>
</serviceList></device></root>"""
        }
    }

    @Test
    fun `times use plain digits in every phone language`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            assertEquals("1:02:03", DlnaRenderer.formatTime(3_723_000))
        } finally {
            Locale.setDefault(before)
        }
    }
}

private const val SETTLE_MS = 100L
