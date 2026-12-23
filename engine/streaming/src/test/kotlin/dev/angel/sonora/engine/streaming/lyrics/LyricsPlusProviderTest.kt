package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.domain.model.LrcParser
import dev.angel.sonora.core.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsPlusProviderTest {

    private val track = testTrack(1).copy(title = "紅蓮華", artist = "LiSA", durationMs = 238_000)

    // Recorte de una respuesta real (3/12).
    private val json = """{"type":"Word","metadata":{"title":"紅蓮華","artist":"LiSA"},"lyrics":[
        {"time":1027,"text":"強くな","syllabus":[{"time":1027,"text":"強"},{"time":1760,"text":"くな"}]},
        {"time":7519,"text":"僕を 連れて","syllabus":[{"time":7519,"text":"otra cosa"}]}]}"""

    @Test
    fun `word times become an enhanced LRC the app already reads`() {
        val lines = LrcParser.parse(LyricsPlusProvider.parse(json, track)!!.syncedLrc!!)
        assertEquals(listOf("強くな", "僕を 連れて"), lines.map { it.text })
        assertEquals(listOf(1020L, 1760L), lines[0].words.map { it.timeMs })
        // Las palabras no forman la línea: se deja entera, sin marcas.
        assertEquals(0, lines[1].words.size)
    }

    @Test
    fun `how long each word lasts is kept for the highlight`() {
        val answer = """{"metadata":{"title":"紅蓮華","artist":"LiSA"},"lyrics":[{"time":1000,"text":"Someone said",
            "syllabus":[{"time":1000,"duration":600,"text":"Someone "},{"time":1900,"duration":300,"text":"said"}]}]}"""
        val line = LrcParser.parse(LyricsPlusProvider.parse(answer, track)!!.syncedLrc!!).single()
        assertEquals("Someone said", line.text)
        assertEquals(listOf<Long?>(1_600, 2_200), line.words.map { it.endMs })
    }

    @Test
    fun `lyrics of another song or that run past the end are rejected`() {
        assertNull(LyricsPlusProvider.parse(json, track.copy(title = "Otra canción")))
        assertNull(LyricsPlusProvider.parse(json, track.copy(durationMs = 4_000)))
        assertNull(LyricsPlusProvider.parse("""{"lyrics":[]}""", track))
    }
}
