package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.testTrack
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `anime and other niche styles are not searched as plain pop or rock`() {
        val anime = listOf("J-Pop", "Anime", "J-Rock", "Pop").mapIndexed { i, g -> testTrack(i.toLong()).copy(genre = g) }
        assertNull(DefaultGenreDiscovery.dominantGenre(anime))
    }

    @Test
    fun `each page starts from other songs of the queue until all were used`() {
        val seeds = (1L..5L).map { testTrack(it) }
        val pages = (0..3).map { DefaultGenreDiscovery.seedsForPage(seeds, it).map { t -> t.id } }
        assertEquals(5, pages.flatten().distinct().size)
        assertEquals(emptyList<Any>(), pages[3])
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

    private fun song(id: String, artist: String, views: Long? = null) =
        RemoteTrack(TrackSource.YOUTUBE, id, "Canción $id", artist, durationMs = 200_000, views = views)

    @Test
    fun `popular music keeps only the songs with millions of views, the most viewed first`() {
        val found = listOf(
            song("a", "Faros", 2_000_000),
            song("b", "Faros", 50_000),
            song("c", "Ruta", 90_000_000),
            song("d", "Ruta", 1_500_000),
            song("e", "Zeta", 3_000_000),
            song("f", "Zeta", 10_000_000),
            song("g", "Lluvia", 1_000_000),
        )
        assertEquals(listOf("c", "f", "e", "a", "d", "g"), DefaultGenreDiscovery.mostViewed(found).map { it.sourceId })
    }

    @Test
    fun `a small style without millions still shows what comes closest`() {
        val found = listOf(song("a", "Faros", 300_000), song("b", "Faros", 2_000), song("c", "Ruta", 1_200_000))
        assertEquals(listOf("c", "a"), DefaultGenreDiscovery.mostViewed(found).map { it.sourceId })
    }

    @Test
    fun `discover keeps what is close to the queue and drops where youtube drifts away`() {
        val fromFirst = listOf(song("1", "Faros"), song("2", "Otro")) +
            (3..7).map { song("$it", "Lejano $it") } +
            song("lejos", "Nada que ver")
        val fromSecond = listOf(song("2", "Otro"), song("cerca", "Ruta"))
        val result = DefaultGenreDiscovery.closest(
            related = listOf(fromFirst, fromSecond),
            deepCuts = listOf(song("raro", "Ruta")),
            nearArtists = setOf("faros", "ruta"),
            random = Random(0),
        ).map { it.sourceId }

        // "2" lo sugieren dos canciones de la cola; "1", "cerca" y "raro" son de artistas de la cola o parecidos.
        assertEquals(listOf("2", "1", "cerca", "raro").sorted(), result.take(4).sorted())
        // Lo que YouTube pone al final (ya de otro estilo) no entra.
        assertFalse("lejos" in result)
    }

    @Test
    fun `discover never fills a page with one artist`() {
        val many = (1..8).map { song("$it", "Faros") }
        val result = DefaultGenreDiscovery.closest(listOf(many), emptyList(), setOf("faros"), Random(0))
        assertEquals(DefaultGenreDiscovery.MAX_PER_ARTIST, result.size)
    }

    @Test
    fun `a niche style is searched by its own name`() {
        val anime = listOf("Anime", "J-Pop", "Anime", "Rock").mapIndexed { i, g -> testTrack(i.toLong()).copy(genre = g) }
        assertEquals("anime", DefaultGenreDiscovery.nicheStyle(anime))
        assertNull(DefaultGenreDiscovery.nicheStyle(listOf(testTrack(1).copy(genre = "Rock"))))
    }

    @Test
    fun `genre and artist searches take turns`() {
        assertEquals(listOf("g1", "a1", "g2", "a2", "g3"), DefaultGenreDiscovery.interleave(listOf("g1", "g2", "g3"), listOf("a1", "a2")))
    }
}
