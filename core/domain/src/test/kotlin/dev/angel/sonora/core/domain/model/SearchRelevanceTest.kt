package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRelevanceTest {

    @Test
    fun `the artist you searched for goes before covers that only mention her`() {
        val found = listOf(
            "Lady Gaga - Bloody Mary (Gaby Bau Remix)" to "GabyBau",
            "Poker Face (Lady Gaga Metal Cover)" to "AEVUM",
            "LADY GAGA" to "Peso Pluma",
            "Die With A Smile" to "Lady Gaga, Bruno Mars",
            "Judas" to "Lady Gaga",
        )
        val ranked = SearchRelevance.rank(found, "lady gaga", { it.first }, { it.second }).map { it.second }
        assertEquals(listOf("Lady Gaga", "Lady Gaga, Bruno Mars", "Peso Pluma", "GabyBau", "AEVUM"), ranked)
    }

    @Test
    fun `accents and capitals do not matter`() {
        assertEquals(SearchRelevance.ARTIST_EXACT, SearchRelevance.score("beyonce", "Halo", "Beyoncé"))
        assertEquals(SearchRelevance.ARTIST_EXACT, SearchRelevance.score("  BAD bunny ", "Tití", "Bad Bunny"))
    }

    @Test
    fun `a phrase must match whole words`() {
        assertTrue(SearchRelevance.score("lady gaga", "Song", "LadyGagaFan") < SearchRelevance.TITLE_CONTAINS)
    }

    @Test
    fun `ties keep the catalog order`() {
        val found = listOf("Alejandro" to "Lady Gaga", "Judas" to "Lady Gaga", "Bad Romance" to "Lady Gaga")
        assertEquals(found, SearchRelevance.rank(found, "lady gaga", { it.first }, { it.second }))
    }
}
