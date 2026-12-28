package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpellFixTest {

    private fun fixed(query: String, vararg suggestions: String) = SpellFix.fromSuggestions(query, suggestions.toList())

    @Test
    fun `what YouTube suggests corrects the spelling`() {
        assertEquals(Spelling.Fixed("shakira"), fixed("shakria", "shakira", "shakira waka waka"))
        assertEquals(Spelling.Fixed("gustavo cerati"), fixed("gustavo cerrati", "gustavo cerati", "gustavo cerati crimen"))
        assertEquals(Spelling.Fixed("bad bunny"), fixed("vad buny", "bad bunny", "bad bunny nuevayol"))
        assertEquals(Spelling.Fixed("queen"), fixed("qeen", "queen", "queen bohemian rhapsody"))
        assertEquals("pegado", Spelling.Fixed("bad bunny"), fixed("badbunny", "bad bunny"))
    }

    @Test
    fun `what is well written or half written is left alone`() {
        assertEquals(Spelling.Right, fixed("shaki", "shakira", "shakira loca"))
        assertEquals(Spelling.Right, fixed("Café Tacvba", "cafe tacvba eres"))
        assertEquals("con un error y la última palabra a medias", Spelling.Fixed("gustavo cer"), fixed("gustabo cer", "gustavo cerati"))
    }

    @Test
    fun `different words are not a spelling mistake`() {
        assertEquals(Spelling.Unknown, fixed("1989", "1999 prince"))
        assertEquals(Spelling.Unknown, fixed("luz de faro", "rock en español"))
        assertEquals(Spelling.Unknown, fixed("shakria"))
        assertEquals("solo la última puede ir a medias", Spelling.Unknown, fixed("la luz", "lady luz"))
        assertEquals("en japonés una letra es otra palabra", Spelling.Unknown, fixed("米津玄帥", "米津玄師"))
    }

    private val mine = mapOf("shakira" to 12, "correa" to 1, "luz" to 3, "cerati" to 5, "metallica" to 4, "marea" to 2)

    @Test
    fun `without internet your own songs correct it`() {
        assertEquals("shakira", SpellFix.fromWords("shakria", mine))
        assertEquals("cerati", SpellFix.fromWords("serati", mine))
        assertEquals("metallica", SpellFix.fromWords("metalica", mine))
        assertEquals("a medio escribir", "shakira", SpellFix.fromWords("shakr", mine))
        assertNull("ya está bien", SpellFix.fromWords("luz", mine))
        assertNull("no se parece a nada", SpellFix.fromWords("beethoven", mine))
    }

    @Test
    fun `a word that exists but you do not have is not swapped for another one`() {
        assertNull(SpellFix.fromWords("corea", mine, strict = true))
        assertEquals("suena igual", "cerati", SpellFix.fromWords("serati", mine, strict = true))
    }
}
