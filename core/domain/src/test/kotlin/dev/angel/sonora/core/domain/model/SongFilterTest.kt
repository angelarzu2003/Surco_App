package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongFilterTest {

    @Test
    fun `short audio is not a song`() {
        assertFalse(SongFilter.isSong("Nota de voz", 12_000))
        assertFalse(SongFilter.isSong("Glimpse of Us", 59_999))
        assertTrue(SongFilter.isSong("Glimpse of Us", 60_000))
    }

    @Test
    fun `hour long mixes and whole albums are not songs to explore`() {
        assertTrue(SongFilter.isLongMix("Pop Hits 2026", 3_600_000))
        assertTrue(SongFilter.isLongMix("Best Pop Songs - 2 Hours", 0))
        assertTrue(SongFilter.isLongMix("Éxitos del pop | 1 hora", 0))
        assertTrue(SongFilter.isLongMix("Nevermind (Full Album)", 0))
        assertFalse(SongFilter.isLongMix("Blue Monday (Extended Mix)", 450_000))
        assertFalse(SongFilter.isLongMix("Bohemian Rhapsody", 355_000))
        assertFalse("sin duración no se sabe", SongFilter.isLongMix("Glimpse of Us", 0))
        assertFalse("un movimiento de sinfonía", SongFilter.isLongMix("Symphony No. 9: IV. Presto", 1_500_000, maxMs = 2_700_000))
    }

    @Test
    fun `an unknown duration does not hide anything`() {
        assertTrue(SongFilter.isSong("Glimpse of Us", 0))
    }

    @Test
    fun `previews, teasers and shorts are not songs even when long`() {
        assertFalse(SongFilter.isSong("Glimpse of Us (Preview)", 180_000))
        assertFalse(SongFilter.isSong("Nuevo álbum - TEASER", 180_000))
        assertFalse(SongFilter.isSong("joji live #shorts", 180_000))
        assertFalse(SongFilter.isSong("Canción (adelanto)", 180_000))
    }

    @Test
    fun `words that only contain those names are fine`() {
        assertTrue(SongFilter.isSong("Previewing the Sun", 180_000))
        assertTrue(SongFilter.isSong("Shortstop", 180_000))
    }
}
