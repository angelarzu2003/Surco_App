package dev.angel.sonora.engine.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Respuesta real de music.youtube.com (05/12/2026), recortada a cuatro canciones. */
class YouTubeMusicRadioTest {

    private val json = requireNotNull(javaClass.classLoader?.getResource("youtube-music-radio.json")).readText()

    @Test
    fun `names come as written, with album and length, and only from official artists`() {
        val radio = YouTubeMusicRadio.parse(json, seedId = "none")

        // "Lamento Boliviano" subido por un usuario: su "artista" no enlaza a ninguna página de artista.
        assertEquals(listOf("EDkQB9b3cBw", "shfQxWKu9uQ", "2x9aY0QJR04"), radio.map { it.sourceId })
        val first = radio.first()
        assertEquals("Rayando el Sol", first.title)
        assertEquals("Maná", first.artist)
        assertEquals("Falta Amor", first.album)
        assertEquals(251_000L, first.durationMs)
        assertEquals(true, first.official)
        assertTrue(first.artworkUrl.orEmpty().startsWith("https://"))
    }

    @Test
    fun `several artists are credited like the rest of the app and the seed song is left out`() {
        val radio = YouTubeMusicRadio.parse(json, seedId = "EDkQB9b3cBw")

        assertEquals(listOf("shfQxWKu9uQ", "2x9aY0QJR04"), radio.map { it.sourceId })
        assertEquals("Bad Bunny feat. Jhayco", radio.last().artist)
    }

    @Test
    fun `an artist whose name looks like a joiner keeps it`() {
        val radio = YouTubeMusicRadio.parse(json.replace("\"Maná\"", "\"X\""), seedId = "none")

        assertEquals("X", radio.first().artist)
    }

    @Test
    fun `tribute and karaoke copies are left out even with an artist page`() {
        val tribute = json.replace("\"Rayando el Sol\"", "\"Rayando el Sol (Originally Performed By Maná) [Tribute Version]\"")
        val radio = YouTubeMusicRadio.parse(tribute, seedId = "none")

        assertEquals(listOf("shfQxWKu9uQ", "2x9aY0QJR04"), radio.map { it.sourceId })
    }
}
