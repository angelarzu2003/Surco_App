package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickAccessRankingTest {

    private val now = 100L * QuickAccessRanking.HALF_LIFE_MS
    private val day = QuickAccessRanking.HALF_LIFE_MS / 7

    private fun play(track: Long, daysAgo: Long, albumId: Long? = track, artist: String = "Artista $track") =
        PlayContext(TrackId(track), now - daysAgo * day, albumId, "Álbum $albumId", artist, "art://$track")

    private fun playlist(id: Long, name: String, updated: Long = 0, songs: Int = 10) = Playlist(
        id = PlaylistId(id),
        name = name,
        description = "",
        coverUri = null,
        trackCount = songs,
        createdAtMs = 0,
        updatedAtMs = updated,
        previewArtwork = emptyList(),
    )

    private fun rank(
        plays: List<PlayContext>,
        playlists: List<Playlist> = emptyList(),
        inLists: Map<PlaylistId, Set<TrackId>> = emptyMap(),
        liked: Set<TrackId> = emptySet(),
        pins: List<String> = emptyList(),
    ) = QuickAccessRanking.rank(QuickAccessSources(plays, playlists, inLists, liked, pins, now))

    @Test
    fun `refreshing home rotates the rest but keeps pins, your top three and only your own artists`() {
        // 10 artistas: el n.º 1 el que más escuchas (10 canciones distintas, 2 escuchas cada una), el 10 el que menos.
        val plays = (1..10).flatMap { a ->
            (1..(12 - a)).flatMap { song -> List(2) { play(a * 100L + song, 0, albumId = null, artist = "Artista $a") } }
        }
        val lists = listOf(playlist(7, "fija"))
        fun keys(round: Int) =
            QuickAccessRanking.rank(QuickAccessSources(plays, lists, emptyMap(), emptySet(), listOf("playlist:7"), now, round = round))
                .map { it.target.key }

        val before = keys(0)
        val rounds = (1..5).map(::keys)
        rounds.forEach { after ->
            assertEquals("lo fijado y tus 3 más escuchados no se mueven", before.take(4), after.take(4))
            assertEquals("no entra nada que no escuches", before.toSet(), after.toSet())
        }
        assertTrue("algo cambia al deslizar", rounds.any { it != before })
        assertEquals("la misma vuelta da lo mismo", keys(3), keys(3))
    }

    @Test
    fun `a removed artist and what only autoplay or a quick skip brought do not show up`() {
        val mine = (1L..4L).flatMap { listOf(play(it, 0, albumId = null, artist = "Mía")) }
        // Sonó sola (autoplay) muchas veces: pesa poco. Saltada enseguida: no cuenta.
        val autoplay = (11L..14L).flatMap { t -> List(2) { play(t, 0, albumId = null, artist = "Noticiero").copy(weight = 0.25) } }
        val skipped = (21L..24L).flatMap { t -> List(5) { play(t, 0, albumId = null, artist = "Saltado").copy(weight = 0.0) } }
        val keys = rank(mine + autoplay + skipped).map { it.target.key }
        assertTrue(keys.indexOf("artist:Mía") < keys.indexOf("artist:Noticiero"))
        assertTrue("artist:Saltado" !in keys)

        val hidden = QuickAccessRanking.rank(
            QuickAccessSources(mine + autoplay, emptyList(), emptyMap(), emptySet(), emptyList(), now, hidden = setOf("artist:Noticiero")),
        ).map { it.target.key }
        assertTrue("artist:Noticiero" !in hidden)
        assertTrue(hidden.none { it == "mix:artist:Noticiero" })
    }

    @Test
    fun `what is played more lately comes first`() {
        val album1 = (11L..13L).map { play(it, 0, albumId = 1) }
        val album2 = (21L..23L).flatMap { listOf(play(it, 0, albumId = 2), play(it, 1, albumId = 2)) }
        val keys = rank(album1 + album2).map { it.target.key }
        assertEquals("album:2", keys.first())
        assertTrue(keys.indexOf("album:2") < keys.indexOf("album:1"))
    }

    @Test
    fun `an old habit weighs less than a recent one`() {
        // Tres escuchas hace 4 semanas (1/16 cada una) contra una de hoy.
        val plays = (11L..13L).map { play(it, 0, albumId = 1) } + (21L..23L).flatMap { t -> List(3) { play(t, 28, albumId = 2) } }
        assertEquals("album:1", rank(plays).first().target.key)
    }

    @Test
    fun `pinned items go first, in the order they were pinned, even without plays`() {
        val lists = listOf(playlist(7, "pato"), playlist(8, "mar"))
        val items = rank(listOf(play(1, 0), play(1, 0)), lists, pins = listOf("playlist:8", "playlist:7"))
        assertEquals(listOf("playlist:8", "playlist:7"), items.take(2).map { it.target.key })
        assertTrue(items.take(2).all { it.pinned })
    }

    @Test
    fun `a playlist adds up the plays of its songs`() {
        val lists = listOf(playlist(7, "pato"))
        val plays = listOf(play(1, 0, albumId = null, artist = ""), play(2, 0, albumId = null, artist = ""))
        val items = rank(plays, lists, mapOf(PlaylistId(7) to setOf(TrackId(1), TrackId(2))))
        assertEquals(listOf("playlist:7"), items.map { it.target.key })
    }

    @Test
    fun `liked songs appear when they are played`() {
        val items = rank(listOf(play(1, 0)), liked = (1L..8L).mapTo(HashSet(), ::TrackId))
        assertTrue(items.any { it.target == QuickAccessTarget.LikedTarget })
    }

    @Test
    fun `without history the newest playlists fill the section`() {
        val lists = listOf(playlist(1, "vieja", updated = 1), playlist(2, "nueva", updated = 5))
        assertEquals(listOf("nueva", "vieja"), rank(emptyList(), lists).map { it.title })
    }

    @Test
    fun `a playlist without songs is never shown`() {
        val keys = rank(emptyList(), playlists = listOf(playlist(1, "Vacía", updated = 2, songs = 0), playlist(2, "Rock"))).map {
            it.target.key
        }
        assertEquals(listOf("playlist:2"), keys)
    }

    @Test
    fun `with little history the gaps are filled with mixes of what you play most`() {
        // Seis canciones distintas, sin álbum ni dos del mismo artista: casi nada que mostrar de "lo tuyo".
        val plays = (1L..9L).map { play(it, daysAgo = it, albumId = null) }
        val items = rank(plays)
        val favorites = items.single { it.target == QuickAccessTarget.MixTarget(QuickMixKind.FAVORITES) }
        assertEquals((1L..9L).map(::TrackId), favorites.tracks)
        assertTrue(items.none { it.target is QuickAccessTarget.PlaylistTarget })
    }

    @Test
    fun `at most 27 items`() {
        val plays = (1L..40L).flatMap { album -> (1L..3L).map { play(album * 10 + it, 0, albumId = album) } }
        assertEquals(QuickAccessRanking.MAX_ITEMS, rank(plays).size)
    }

    @Test
    fun `small playlists, single songs of an album and few likes do not take a cell unless pinned`() {
        val lists = listOf(playlist(1, "Dos", updated = 2, songs = 2), playlist(2, "Grande", updated = 1))
        val plays = listOf(play(1, 0, albumId = 9), play(2, 0, albumId = 9))
        val keys = rank(plays, lists, liked = setOf(TrackId(1))).map { it.target.key }
        assertTrue("playlist:2" in keys)
        assertTrue("playlist:1" !in keys && "album:9" !in keys && QuickAccessTarget.LikedTarget.key !in keys)
        assertTrue("playlist:1" in rank(plays, lists, pins = listOf("playlist:1")).map { it.target.key })
    }

    @Test
    fun `a channel with a single song is not an artist, an artist with two songs is`() {
        val plays = listOf(
            play(1, 0, albumId = null, artist = "bayam400"),
            play(1, 1, albumId = null, artist = "bayam400"),
            play(2, 0, albumId = null, artist = "The Offspring"),
            play(3, 1, albumId = null, artist = "The Offspring"),
        )
        val artists = rank(plays).map { it.target }.filterIsInstance<QuickAccessTarget.ArtistTarget>().map { it.name }
        assertEquals(listOf("The Offspring"), artists)
    }

    @Test
    fun `the same artist written as a channel or with guests counts once, and one song played a lot also counts`() {
        val plays = listOf(
            play(1, 0, albumId = null, artist = "OllyMursVEVO"),
            play(2, 0, albumId = null, artist = "Olly Murs feat. Flo Rida"),
            play(3, 1, albumId = null, artist = "Olly Murs"),
            play(4, 0, albumId = null, artist = "Tame Impala - Topic"),
            play(5, 0, albumId = null, artist = "Brandy"),
            play(5, 1, albumId = null, artist = "Brandy"),
            play(5, 2, albumId = null, artist = "Brandy"),
        )
        val artists = rank(plays).map { it.target }.filterIsInstance<QuickAccessTarget.ArtistTarget>().map { it.name }
        assertEquals(listOf("Olly Murs", "Brandy"), artists)

        val hidden = QuickAccessRanking.rank(
            QuickAccessSources(plays, emptyList(), emptyMap(), emptySet(), emptyList(), now, hidden = setOf("artist:OllyMursVEVO")),
        ).map { it.target }.filterIsInstance<QuickAccessTarget.ArtistTarget>().map { it.name }
        assertEquals(listOf("Brandy"), hidden)
    }
}
