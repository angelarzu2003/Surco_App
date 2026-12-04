package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.engine.streaming.provider.KhinsiderProvider.Companion.durationMs
import dev.angel.sonora.engine.streaming.provider.KhinsiderProvider.Companion.flacInfo
import dev.angel.sonora.engine.streaming.provider.KhinsiderProvider.Companion.mp3Kbps
import dev.angel.sonora.engine.streaming.provider.KhinsiderProvider.Companion.parseAlbum
import dev.angel.sonora.engine.streaming.provider.KhinsiderProvider.Companion.parseResolve
import dev.angel.sonora.engine.streaming.provider.KhinsiderProvider.Companion.parseSearch
import dev.angel.sonora.engine.streaming.provider.KhinsiderProvider.Companion.rank
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Con respuestas reales de khinsider.squid.wtf (recortadas). */
class KhinsiderProviderTest {

    private val botw = parseAlbum(
        """{"name":"Breath Of The Wild: Orchestrated","coverUrl":"https://x/cover.jpg","primaryArtist":"Orquesta",
        "availableFormats":["mp3","flac"],"tracks":[
        {"number":1,"title":"Korok Forest (From The Legend Of Zelda - Breath Of The Wild)","duration":"3:01","url":"https://k/01.%2520Korok.mp3"},
        {"number":2,"title":"Hyrule Castle","duration":"4:10","url":"https://k/02.mp3"},{"title":"sin url"}]}""",
        "https://k/album",
    )

    @Test
    fun `reads the album hits of a search`() {
        val hits = parseSearch("""{"items":[{"title":"BOTW","url":"https://k/a"},{"title":"sin url"}],"totalMatches":2}""")
        assertEquals(listOf(KhinsiderProvider.AlbumHit("BOTW", "https://k/a")), hits)
    }

    @Test
    fun `an album becomes songs like any other source`() {
        val song = rank("korok forest", listOf(botw)).single()
        assertEquals(TrackSource.KHINSIDER, song.source)
        assertEquals("https://k/01.%2520Korok.mp3", song.sourceId)
        assertEquals("Orquesta", song.artist)
        assertEquals("Breath Of The Wild: Orchestrated", song.album)
        assertEquals(181_000L, song.durationMs)
        assertEquals("https://x/cover.jpg", song.artworkUrl)
    }

    @Test
    fun `searching the game name lists the album songs`() {
        assertEquals(2, rank("breath of the wild orchestrated", listOf(botw)).size)
    }

    @Test(expected = IOException::class)
    fun `an error answer is not an empty album`() {
        parseAlbum("""{"error":"URL required"}""", "x")
    }

    @Test
    fun `reads both links`() {
        val links = parseResolve("""{"mp3":"https://v/01.mp3","flac":"https://v/01.flac","directUrl":"https://v/01.flac"}""")
        assertEquals("https://v/01.flac", links.flac)
        assertEquals("https://v/01.mp3", links.mp3)
        assertNull(parseResolve("""{"mp3":"https://v/01.mp3"}""").flac)
    }

    @Test
    fun `the real flac header says 24 bit 48 kHz`() {
        // Primeros 42 bytes del FLAC de "Korok Forest" en la página.
        val hex = "664c614300000022100010000007280053fb0bb803700084" + "2e316d5914ef88b9e7b60bada991e3a62123"
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertEquals(KhinsiderProvider.FlacInfo(48_000, 24), flacInfo(bytes))
        assertNull(flacInfo(ByteArray(42)))
    }

    @Test
    fun `mp3 kbps come from size and length`() {
        assertEquals(320, mp3Kbps(7_321_115, 181_000))
        assertNull(mp3Kbps(100, 0))
    }

    @Test
    fun `durations with minutes and hours`() {
        assertEquals(181_000L, durationMs("3:01"))
        assertEquals(3_723_000L, durationMs("1:02:03"))
        assertEquals(0L, durationMs(null))
    }
}
