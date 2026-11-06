package dev.angel.sonora.engine.youtube

import dev.angel.sonora.engine.youtube.OfficialArtists.Candidate
import org.junit.Assert.assertEquals
import org.junit.Test

class OfficialArtistsTest {

    private fun c(name: String, subs: Long, pos: Int, verified: Boolean = false) =
        Candidate("https://music.youtube.com/channel/$pos", name, "img$pos", verified, subs, pos)

    @Test
    fun `the official artist wins over the automatic channel and fan channels`() {
        val found = listOf(
            c("Panic! At The Disco - Topic", 120_000, 0),
            c("Panic! At The Disco Fans", 9_000, 1),
            c("Panic! at the Disco", 5_100_000, 2),
            c("Panic! At The Disco VEVO", 2_000_000, 3),
            c("Fall Out Boy", 8_000_000, 4),
        )
        val ranked = OfficialArtists.rank("panic at the disco", found)
        assertEquals(listOf("Panic! at the Disco", "Fall Out Boy"), ranked.map { it.name })
        assertEquals("img2", ranked.first().artworkUrl)
    }

    @Test
    fun `a verified channel wins even with fewer subscribers`() {
        val found = listOf(c("Joji", 3_000_000, 0), c("Joji", 1_000_000, 1, verified = true))
        assertEquals(1, OfficialArtists.rank("joji", found).single().position)
    }

    @Test
    fun `without subscriber data the order of YouTube is kept`() {
        val found = listOf(c("Café Tacvba", -1, 0), c("Cafe Tacuba", -1, 1), c("Caifanes", -1, 2))
        assertEquals(listOf(0, 1, 2), OfficialArtists.rank("café tacvba", found).map { it.position })
    }

    @Test
    fun `names compare without accents, punctuation or channel suffixes`() {
        assertEquals(OfficialArtists.key("Panic! at the Disco"), OfficialArtists.key("panicatthediscoVEVO"))
        assertEquals(OfficialArtists.key("Maná"), OfficialArtists.key("Mana - Topic"))
    }
}
