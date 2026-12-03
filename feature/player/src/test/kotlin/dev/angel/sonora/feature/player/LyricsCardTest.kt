package dev.angel.sonora.feature.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.angel.sonora.core.domain.model.LrcParser
import dev.angel.sonora.core.domain.model.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsCardTest {

    @Test
    fun `starts at the verse that is playing, skipping blank lines`() {
        val lyrics = Lyrics(LrcParser.parse("[00:01.00]Uno\n[00:02.00]\n[00:03.00]Dos"), plain = null)
        assertEquals(1, firstLine(lyrics, startAt = 2))
        assertEquals(0, firstLine(lyrics, startAt = 1))
        assertEquals(0, firstLine(lyrics, startAt = -1))
    }

    @Test
    fun `at most five lines can be chosen`() {
        val five = (0..4).toSet()
        assertEquals(five, toggled(five, 9))
        assertEquals(setOf(0, 1, 2, 3), toggled(five, 4))
        assertEquals(setOf(7), toggled(emptySet(), 7))
    }

    @Test
    fun `the card is never black nor too light for white text`() {
        listOf(Color.Black, Color.White, Color.Yellow, Color(0xFF15151C)).forEach { tint ->
            val light = cardTop(tint).luminance()
            assertTrue("$tint -> $light", light in 0.02f..0.18f)
        }
    }
}
