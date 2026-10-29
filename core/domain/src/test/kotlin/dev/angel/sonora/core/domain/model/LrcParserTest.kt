package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun `reads timestamps, skips metadata and sorts lines`() {
        val lines = LrcParser.parse(
            """
            [ar:Daft Punk]
            [ti:One More Time]
            [01:03.76] One more time
            [00:30.75] One more time
            [00:33.18]
            """.trimIndent(),
        )
        assertEquals(listOf(30_750L, 33_180L, 63_760L), lines.map { it.timeMs })
        assertEquals("One more time", lines.first().text)
        assertEquals("", lines[1].text)
    }

    @Test
    fun `a line with several timestamps repeats (choruses)`() {
        val lines = LrcParser.parse("[00:10.00][01:20.5]Coro")
        assertEquals(listOf(10_000L, 80_500L), lines.map { it.timeMs })
        assertTrue(lines.all { it.text == "Coro" })
    }

    @Test
    fun `offset moves every line and words have their own times`() {
        val lines = LrcParser.parse("[offset:+500]\n[00:02.00]<00:02.00>Luz <00:02.60>de <00:03.10>neón")
        val line = lines.single()
        assertEquals(1_500L, line.timeMs)
        assertEquals("Luz de neón", line.text)
        assertEquals(listOf(1_500L, 2_100L, 2_600L), line.words.map { it.timeMs })
        assertEquals("neón", line.words.last().text)
    }

    @Test
    fun `the current line is the last one that already started`() {
        val lyrics = Lyrics(LrcParser.parse("[00:01.00]a\n[00:05.00]b\n[00:09.00]c"), plain = null)
        assertEquals(-1, lyrics.lineAt(500))
        assertEquals(0, lyrics.lineAt(1_000))
        assertEquals(1, lyrics.lineAt(8_999))
        assertEquals(2, lyrics.lineAt(60_000))
    }
}
