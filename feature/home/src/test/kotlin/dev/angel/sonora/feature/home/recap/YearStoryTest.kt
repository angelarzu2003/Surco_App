package dev.angel.sonora.feature.home.recap

import dev.angel.sonora.core.domain.model.Recap
import dev.angel.sonora.core.domain.model.RecapCount
import dev.angel.sonora.core.domain.model.RecapPeriod
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YearStoryTest {

    @Test
    fun `december and january invite to the year that is ending or just ended`() {
        assertTrue(YearStory.inSeason(LocalDate.of(2026, 12, 1)))
        assertTrue(YearStory.inSeason(LocalDate.of(2027, 1, 31)))
        assertFalse(YearStory.inSeason(LocalDate.of(2027, 2, 1)))
        assertFalse(YearStory.inSeason(LocalDate.of(2026, 11, 30)))
        assertEquals(2026, YearStory.yearFor(LocalDate.of(2026, 12, 21)))
        assertEquals(2026, YearStory.yearFor(LocalDate.of(2027, 1, 10)))
    }

    @Test
    fun `pages without data are skipped`() {
        val bare = recap()
        assertEquals(listOf(StoryPage.INTRO, StoryPage.MINUTES, StoryPage.FINAL), StoryPage.of(bare))

        assertEquals("solo historial importado", listOf(StoryPage.INTRO, StoryPage.FINAL), StoryPage.of(bare.copy(minutes = 0)))

        val full = recap().copy(topArtists = listOf(RecapCount("Faros", 10, 30)), favoriteHour = 22, longestStreakDays = 4)
        assertEquals(
            listOf(StoryPage.INTRO, StoryPage.MINUTES, StoryPage.ARTIST, StoryPage.MOMENTS, StoryPage.FINAL),
            StoryPage.of(full),
        )
    }

    @Test
    fun `hours go to the nearest one`() {
        assertEquals(4, roundedHours(236))
        assertEquals(1, roundedHours(60))
        assertEquals(2, roundedHours(90))
    }

    private fun recap() = Recap(
        period = RecapPeriod(2026),
        minutes = 120,
        plays = 30,
        distinctTracks = 12,
        distinctArtists = 5,
        topArtists = emptyList(),
        topTracks = emptyList(),
        topGenres = emptyList(),
        averageBpm = null,
        favoriteHour = null,
        discovery = null,
        newTracks = 0,
    )
}
