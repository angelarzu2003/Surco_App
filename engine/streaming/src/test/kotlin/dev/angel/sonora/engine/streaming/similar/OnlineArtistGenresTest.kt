package dev.angel.sonora.engine.streaming.similar

import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineArtistGenresTest {

    @Test
    fun `only the most used tags that are genres are kept`() {
        val tags = listOf(
            "seen live" to 100,
            "reggaeton" to 90,
            "Latin" to 70,
            "puerto rican" to 60,
            "trap latino" to 40,
            "urbano" to 30,
            "favorites" to 20,
            "dembow" to 5,
        )
        assertEquals(listOf("reggaeton", "latin", "trap latino"), OnlineArtistGenres.genreTags(tags))
    }

    @Test
    fun `without genre tags there is nothing`() {
        assertEquals(emptyList<String>(), OnlineArtistGenres.genreTags(listOf("female vocalists" to 100, "2010s" to 50)))
    }
}
