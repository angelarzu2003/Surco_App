package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.domain.model.LyricsScript
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineLyricsRomanizerTest {

    @Test
    fun `each line keeps its own reading`() {
        val json = """[[[null,null,null,"Tsuyoku nareru ◆ boku o tsurete susume"]],null,"ja"]"""
        assertEquals(listOf("Tsuyoku nareru", "boku o tsurete susume"), OnlineLyricsRomanizer.parse(json, 2))
    }

    @Test
    fun `merged lines are not shown out of place`() {
        val json = """[[[null,null,null,"Tsuyoku nareru boku o"]],null,"ja"]"""
        assertThrows(IOException::class.java) { OnlineLyricsRomanizer.parse(json, 2) }
    }

    @Test
    fun `only non latin scripts need it and kana means japanese`() {
        assertTrue(LyricsScript.needsRomanization("夜に駆ける"))
        assertTrue(LyricsScript.needsRomanization("사랑해요"))
        assertFalse(LyricsScript.needsRomanization("Corazón, ¿qué más? 100%"))
        assertEquals("ja", LyricsScript.languageOf(listOf("夜空", "君は")))
        assertEquals("zh-CN", LyricsScript.languageOf(listOf("夜空")))
        assertEquals("ko", LyricsScript.languageOf(listOf("사랑해요")))
    }
}
