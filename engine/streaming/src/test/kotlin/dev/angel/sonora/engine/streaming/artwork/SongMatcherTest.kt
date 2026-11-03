package dev.angel.sonora.engine.streaming.artwork

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongMatcherTest {

    private fun judge(fileName: String, durationMs: Long, title: String, artist: String, seconds: Int) = SongMatcher.judge(
        SongNameParser.parse(fileName, ""),
        durationMs,
        SongCandidate(title, artist, "", seconds * 1000L, "https://x/a.jpg"),
    )

    @Test
    fun `a typo or a glued word is still the same word`() {
        assertTrue(SongMatcher.similar("deat", "death"))
        assertTrue(SongMatcher.similar("bachelr", "bachelor"))
        assertTrue(SongMatcher.similar("shadowsx", "shadows"))
        assertFalse(SongMatcher.similar("bachelorette", "bachelor"))
        assertFalse(SongMatcher.similar("pop", "pip")) // palabras cortas: exactas
        assertFalse(SongMatcher.similar("5", "6"))
    }

    @Test
    fun `with the artist in the name a video a bit longer still matches`() {
        val verdict = judge("y2mate.com - robbie_williams_rock_dj_BnO3nijfYmU", 266_500, "Rock DJ", "Robbie Williams", 255)!!
        assertTrue(verdict.accepted && verdict.artistConfirmed)
        assertFalse(judge("robbie williams rock dj", 120_000, "Rock DJ", "Robbie Williams", 255)!!.accepted)
    }

    @Test
    fun `without the artist the duration must be almost the same`() {
        val exact = judge("Deat-of.bachelor-", 203_500, "Death of a Bachelor", "Panic! At the Disco", 203)!!
        assertTrue(exact.accepted && exact.exact && !exact.artistConfirmed)
        assertFalse(judge("Deat-of.bachelor-", 230_000, "Death of a Bachelor", "Panic! At the Disco", 203)!!.accepted)
    }

    @Test
    fun `other versions, other songs and the artist name as title are not the song`() {
        assertNull(judge("caravan palace aftermath", 186_000, "Aftermath (Paul-Marie Barbier Remix)", "Caravan Palace", 183))
        assertEquals(true, judge("dj mehdi lucky boy outlines remix", 267_000, "Lucky Boy (Outlines Remix)", "DJ Mehdi", 268)?.accepted)
        assertNull(judge("caravan palace comics album version", 212_000, "Aftermath", "Caravan Palace", 185))
        assertNull(judge("いのちの食べ方 - Eve MV", 230_000, "Eve (feat. Miss Kitty)", "Eve", 230))
        assertNull(judge("Lyrics Letra Sub", 200_000, "Lyrics", "Alguien", 200))
        assertNull(judge("Shakira - Hips Dont Lie", 218_000, "Hips Don't Lie (Karaoke Version)", "Ameritz", 218))
    }
}
