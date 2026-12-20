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
    fun `artist plus song puts the original first, ahead of parodies and karaoke that name both`() {
        // Lo que dio YouTube al buscar "daft punk get lucky" en el teléfono, en su orden.
        val found = listOf(
            "Daft Punk - Get Lucky (Parody)" to "Tobuscus",
            "Get Lucky (feat. Pharrell Williams and Nile Rodgers)" to "Daft Punk",
            "Get Lucky (Daft Punk)" to "Karolina Protsenko",
            "Get Lucky (Originally Performed By Daft Punk) [Karaoke Version]" to "Karaoke Idols",
        )
        val ranked = SearchRelevance.rank(found, "daft punk get lucky", { it.first }, { it.second }).map { it.second }
        // La parodia y el karaoke bajan aunque su título diga las dos cosas.
        assertEquals(listOf("Daft Punk", "Karolina Protsenko", "Tobuscus", "Karaoke Idols"), ranked)
    }

    @Test
    fun `the song can come before the artist and the last word can be half typed`() {
        assertEquals(SearchRelevance.ARTIST_AND_TITLE, SearchRelevance.score("blinding lights the weeknd", "Blinding Lights", "The Weeknd"))
        assertEquals(SearchRelevance.ARTIST_AND_TITLE, SearchRelevance.score("the weeknd blinding lig", "Blinding Lights", "The Weeknd"))
        // Con un artista de varios nombres basta el que se escribió.
        val collab = SearchRelevance.score("bruno mars die with", "Die With A Smile", "Lady Gaga, Bruno Mars")
        assertEquals(SearchRelevance.ARTIST_AND_TITLE, collab)
    }

    @Test
    fun `artist plus song needs both parts`() {
        // Todo es del título: no hay parte del artista.
        assertTrue(SearchRelevance.score("get lucky", "Get Lucky", "Daft Punk") < SearchRelevance.ARTIST_AND_TITLE)
        // Una palabra que no está en ningún lado.
        assertTrue(SearchRelevance.score("daft punk get happy", "Get Lucky", "Daft Punk") < SearchRelevance.ARTIST_AND_TITLE)
        // El trozo del artista va en palabras enteras: "daf" no es "Daft".
        assertTrue(SearchRelevance.score("daf get lucky", "Get Lucky", "Daft Punk") < SearchRelevance.ARTIST_AND_TITLE)
        // Y es el nombre completo de un artista: "lady gaga" no es "Gaga" de "Lady Bird".
        assertTrue(SearchRelevance.score("lady gaga", "Gaga", "Lady Bird") < SearchRelevance.ARTIST_CONTAINS)
        assertEquals(SearchRelevance.ARTIST_AND_TITLE, SearchRelevance.score("lady gaga judas", "Judas", "Lady Gaga feat. Someone"))
    }

    @Test
    fun `ties keep the catalog order`() {
        val found = listOf("Alejandro" to "Lady Gaga", "Judas" to "Lady Gaga", "Bad Romance" to "Lady Gaga")
        assertEquals(found, SearchRelevance.rank(found, "lady gaga", { it.first }, { it.second }))
    }

    @Test
    fun `all catalogs together, by relevance and with youtube first on a tie`() {
        fun song(source: TrackSource, title: String, artist: String) =
            RemoteTrack(source, "$artist-$title", title, artist, durationMs = 200_000)
        val merged = SearchRelevance.merge(
            "die with a smile",
            mapOf(
                TrackSource.AUDIUS to listOf(song(TrackSource.AUDIUS, "DIE WITH A SMILE", "San Turruido")),
                TrackSource.YOUTUBE to listOf(
                    song(TrackSource.YOUTUBE, "Lady Gaga, Bruno Mars - Die With A Smile", "LandsXScapes"),
                    song(TrackSource.YOUTUBE, "Die With A Smile", "Lady Gaga feat. Bruno Mars"),
                ),
            ),
        )
        assertEquals(listOf("Lady Gaga feat. Bruno Mars", "San Turruido", "LandsXScapes"), merged.map { it.artist })
    }

    @Test
    fun `a karaoke channel goes below the original unless karaoke is searched`() {
        val original = SearchRelevance.score("save your tears", "Save Your Tears", "The Weeknd")
        val karaoke = SearchRelevance.score("save your tears", "Save Your Tears", "ZZang KARAOKE")
        assertTrue("$original > $karaoke", original > karaoke)
        assertEquals(
            SearchRelevance.score("save your tears karaoke", "Save Your Tears", "The Weeknd") <
                SearchRelevance.score("save your tears karaoke", "Save Your Tears", "ZZang KARAOKE"),
            true,
        )
    }

    @Test
    fun `karaoke tracks that say so go below the original remix`() {
        val query = "save your tears ariana"
        val original = SearchRelevance.score(query, "Save Your Tears (with Ariana Grande) (Remix)", "The Weeknd feat. Ariana Grande")
        val karaoke = SearchRelevance.score(
            query,
            "Save Your Tears (Remix) (Originally Perfomed By The Weeknd, Ariana Grande)",
            "karaoke SESH",
        )
        val popularized = SearchRelevance.score(query, "Save Your Tears (Remix) [Made Popular By The Weeknd & Ariana Grande]", "Party Tyme")
        assertTrue("$original > $karaoke", original > karaoke)
        assertTrue("$original > $popularized", original > popularized)
    }

    private fun focus(query: String, songs: List<Pair<String, String>>) = SearchRelevance.focus(query, songs, { it.first }, { it.second })

    @Test
    fun `searching artist and title shows that song and more of the same artist, not similar songs of others`() {
        val found = listOf(
            "Get Lucky" to "Daft Punk feat. Pharrell Williams",
            "Get Lucky (Daft Punk Cover)" to "Some Band",
            "Happy" to "Pharrell Williams",
            "One More Time" to "Daft Punk",
            "Blurred Lines" to "Robin Thicke",
        )

        assertEquals(
            listOf("Get Lucky", "One More Time", "Happy"),
            focus("daft punk get lucky", found).map { it.first },
        )
    }

    @Test
    fun `searching the exact title puts its artist first and keeps only songs with that same name from others`() {
        val found = listOf(
            "Rosas" to "La Oreja de Van Gogh",
            "Rosas" to "Otro Grupo",
            "Rosas rojas" to "Alguien",
            "Puedes contar conmigo" to "La Oreja de Van Gogh",
        )

        assertEquals(
            listOf("Rosas" to "La Oreja de Van Gogh", "Puedes contar conmigo" to "La Oreja de Van Gogh", "Rosas" to "Otro Grupo"),
            focus("rosas", found),
        )
    }

    @Test
    fun `searching an artist or loose words keeps every result`() {
        val found = listOf("Die With A Smile" to "Lady Gaga, Bruno Mars", "Poker Face" to "Lady Gaga", "Smile" to "Otro")

        assertEquals(found, focus("lady gaga", found))
        assertEquals(found, focus("smile", found))
    }

    @Test
    fun `a title in two languages counts as exact with either half`() {
        // YouTube Music llama así a las canciones japonesas: con "blue cheese" debe ganar a la par de las que se llaman así.
        val bilingual = SearchRelevance.score("blue cheese", "ブルーチーズ - Blue Cheese", "Mulasaki Ima")
        assertEquals(SearchRelevance.TITLE_EXACT, bilingual)
        assertEquals(SearchRelevance.TITLE_EXACT, SearchRelevance.score("ブルーチーズ", "ブルーチーズ - Blue Cheese", "Mulasaki Ima"))
        assertEquals(
            SearchRelevance.ARTIST_AND_TITLE,
            SearchRelevance.score("blue cheese mulasaki ima", "ブルーチーズ - Blue Cheese", "Mulasaki Ima"),
        )
        val items = listOf("ブルーチーズ - Blue Cheese" to "Mulasaki Ima", "Blue Cheese" to "maniken05", "Blue Moon" to "Otro")
        val shown = SearchRelevance.focus("blue cheese", items, { it.first }, { it.second })
        assertEquals(listOf("Mulasaki Ima", "maniken05"), shown.map { it.second })
    }
}
