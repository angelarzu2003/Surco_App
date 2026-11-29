package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.domain.model.TranslationResult
import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineLyricsTranslatorTest {

    @Test
    fun `each line gets its translation, empty lines stay empty`() {
        val lines = listOf("Hello darkness", "", "my old friend")
        val json = """[[["Hola oscuridad\n","Hello darkness\n",null,null,10],["\n","\n"],""" +
            """["mi vieja amiga","my old friend",null,null,10]],null,"en"]"""
        val result = OnlineLyricsTranslator.parse(json, lines, "es") as TranslationResult.Done
        assertEquals("en", result.sourceLanguage)
        assertEquals(listOf("Hola oscuridad", null, "mi vieja amiga"), result.lines)
    }

    @Test
    fun `lyrics already in the phone language are left alone`() {
        val json = """[[["Hola","Hola",null,null,10]],null,"es"]"""
        assertEquals(TranslationResult.SameLanguage, OnlineLyricsTranslator.parse(json, listOf("Hola"), "es"))
    }

    @Test
    fun `if the translator merges lines nothing is shown out of place`() {
        val json = """[[["Una sola línea","Line one\nLine two",null,null,10]],null,"en"]"""
        assertEquals(
            TranslationResult.Failed(TranslationResult.Reason.ERROR),
            OnlineLyricsTranslator.parse(json, listOf("Line one", "Line two"), "es"),
        )
    }

    @Test
    fun `the chrome translator answer is read line by line too`() {
        // Respuesta real de clients5.google.com (28/11).
        val json = """[["en mis ojos

indispuesto","en"]]"""
        val result = OnlineLyricsTranslator.parseChrome(json, listOf("In my eyes", "", "Indisposed"), "es") as TranslationResult.Done
        assertEquals(listOf("en mis ojos", null, "indispuesto"), result.lines)
        assertEquals(TranslationResult.SameLanguage, OnlineLyricsTranslator.parseChrome("""[["Hola","es"]]""", listOf("Hola"), "es"))
    }
}
