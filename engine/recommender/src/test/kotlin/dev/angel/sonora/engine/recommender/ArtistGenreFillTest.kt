package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.testing.FakeArtistGenreSource
import dev.angel.sonora.core.testing.FakeArtistGenreStore
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtistGenreFillTest {

    @Test
    fun `a song without a genre tag takes the one of its artist, and a tagged one keeps its own`() = runTest {
        val store = FakeArtistGenreStore(mutableMapOf("bad bunny" to "reggaeton, latin, trap latino"))
        val fill = ArtistGenreFill(store, FakeArtistGenreSource())
        val tracks = listOf(
            testTrack(1, artist = "Bad Bunny").copy(genre = null),
            testTrack(2, artist = "Bad Bunny").copy(genre = "Pop"),
            testTrack(3, artist = "Nadie").copy(genre = ""),
        )
        val filled = fill.fill(tracks).map { it.genre }
        // "reggaeton" (latino) y no todo junto: "trap" lo haría pasar por hip hop.
        assertEquals(listOf("reggaeton", "Pop", ""), filled)
    }

    @Test
    fun `a collaboration uses the genre of the first known artist`() {
        val known = mapOf("peso pluma" to "Música Mexicana")
        assertEquals("Música Mexicana", ArtistGenreFill.genreFor("Natanael Cano, Peso Pluma", known))
        assertEquals("Música Mexicana", ArtistGenreFill.genreFor("Peso Pluma feat. Alguien", known))
        assertNull(ArtistGenreFill.genreFor("Otro", known))
    }

    @Test
    fun `a niche style without an explore genre is kept as it is`() {
        assertEquals("j-pop", ArtistGenreFill.pick("anime, j-pop"))
        assertEquals("anime", ArtistGenreFill.pick("anime, vocaloid"))
    }

    @Test
    fun `each artist is asked once, a few at a time, and unknown ones are not asked again`() = runTest {
        val store = FakeArtistGenreStore(mutableMapOf("ruta" to "Rock"))
        val source = FakeArtistGenreSource(mapOf("Faros" to "rock, alternative"))
        val fill = ArtistGenreFill(store, source)

        fill.learn(listOf("Ruta", "Faros", "Desconocido", "Otro más"), limit = 2)
        assertEquals(listOf("Faros", "Desconocido"), source.asked)
        assertEquals("rock, alternative", store.genres["faros"])
        assertEquals(true, "desconocido" in store.genres)

        fill.learn(listOf("Ruta", "Faros", "Desconocido", "Otro más"), limit = 2)
        assertEquals(listOf("Faros", "Desconocido", "Otro más"), source.asked)
    }
}
