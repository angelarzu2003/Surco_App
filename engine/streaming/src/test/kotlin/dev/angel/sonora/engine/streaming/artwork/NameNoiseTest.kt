package dev.angel.sonora.engine.streaming.artwork

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NameNoiseTest {

    @Test
    fun `the tuning and the web page are removed from the name`() {
        assertEquals("あっちゅうま ACCHUMA - 7co", NameNoise.without("432Hzあっちゅうま ACCHUMA - 7co"))
        assertEquals("Imagine John Lennon", NameNoise.without("Imagine [432 Hz] John Lennon"))
        assertEquals("Where Them Girls At (Nicky Romero Remix)", NameNoise.without("[JUW.ru] Where Them Girls At (Nicky Romero Remix)"))
        assertEquals("Aftermath", NameNoise.without("www.musica-gratis.com.mx - Aftermath"))
        assertEquals("Judas - Lady Gaga", NameNoise.without("Judas - Lady Gaga (mp3sitio.club)"))
    }

    @Test
    fun `names that only look like a page are left alone`() {
        val names = listOf(
            "Judas", "J.Balvin - Mi Gente", "will.i.am - Scream & Shout", "Dr.Dre (feat. Eminem)", "Mr.Brightside", "24K Magic", "Hz",
            "Titanium Remixed.by DJ Uno", "Daft.Punk.Get.Lucky",
        )
        names.forEach { name ->
            assertNull(name, NameNoise.without(name))
            assertFalse(name, NameNoise.namesSite(name))
        }
        // Se llama así: no quedaría nada que buscar.
        assertNull(NameNoise.without("528Hz"))
        assertTrue(NameNoise.namesSite("[JUW.ru] Where Them Girls At"))
        assertFalse(NameNoise.namesSite("432Hz Imagine"))
    }
}
