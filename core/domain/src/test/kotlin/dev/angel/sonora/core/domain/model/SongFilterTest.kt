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
