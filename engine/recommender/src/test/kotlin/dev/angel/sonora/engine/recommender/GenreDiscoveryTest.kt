package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GenreDiscoveryTest {

    @Test
    fun `the genre that repeats the most among the tags wins`() {
        val seeds = listOf(
            testTrack(1).copy(genre = "Rock en Español"),
            testTrack(2).copy(genre = "Alternative Rock"),
            testTrack(3).copy(genre = "Pop"),
            testTrack(4).copy(genre = null),
        )
        assertEquals(ExploreGenre.ROCK, DefaultGenreDiscovery.dominantGenre(seeds))
    }

    @Test
    fun `without tags or with a scattered mix there is no single genre`() {
        assertNull(DefaultGenreDiscovery.dominantGenre(listOf(testTrack(1).copy(genre = null))))
        val mixed = listOf("rock", "pop", "jazz", "house", "salsa").mapIndexed { i, g -> testTrack(i.toLong()).copy(genre = g) }
        assertNull(DefaultGenreDiscovery.dominantGenre(mixed))
    }

    @Test
    fun `the most repeated artists of the queue come first`() {
        val seeds = listOf(
            testTrack(1, artist = "Café Tacvba"),
            testTrack(2, artist = "Café Tacvba"),
            testTrack(3, artist = "Faros"),
        )
        assertEquals("cafe tacvba", DefaultGenreDiscovery.topArtists(seeds).first())
    }

    @Test
    fun `genre and artist searches take turns`() {
        assertEquals(listOf("g1", "a1", "g2", "a2", "g3"), DefaultGenreDiscovery.interleave(listOf("g1", "g2", "g3"), listOf("a1", "a2")))
    }
}
