package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistMatchTest {

    @Test
    fun `a short name inside another artist does not count`() {
        assertFalse(ArtistMatch.isBy("Sia", "Anastasia"))
        assertFalse(ArtistMatch.isBy("Joji", "Jojina"))
        assertFalse(ArtistMatch.isBy("Sia", ""))
    }

    @Test
    fun `guests, channels, accents and capitals do not matter`() {
        listOf("Sia", "SIA", "Sia, Diplo", "Diplo & Sia", "Diplo feat. Sia", "Sia ft. Sean Paul", "Sia - Topic", "SiaVEVO")
            .forEach { assertTrue(it, ArtistMatch.isBy("Sia", it)) }
        assertTrue(ArtistMatch.isBy("Café Tacvba", "Cafe Tacvba"))
        assertTrue(ArtistMatch.isBy("Simon & Garfunkel", "Simon & Garfunkel"))
    }

    @Test
    fun `a name without letters is compared as it is`() {
        assertTrue(ArtistMatch.isBy("!!!", "!!!"))
        assertFalse(ArtistMatch.isBy("!!!", "???"))
    }
}
