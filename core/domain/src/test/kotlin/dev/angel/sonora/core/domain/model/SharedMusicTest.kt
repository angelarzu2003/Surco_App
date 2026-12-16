package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedMusicTest {
    private fun track(id: Long, title: String, artist: String, source: TrackSource = TrackSource.YOUTUBE, sourceId: String = "") = Track(
        TrackId(id),
        source,
        if (source == TrackSource.LOCAL) "content://media/$id" else RemoteTrack.remoteUri(source, sourceId),
        title,
        artist,
        "",
        null,
        0,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        0,
        false,
    )

    private val online = track(1, "Rosas", "La Oreja de Van Gogh", sourceId = "abcdefghijk")
    private val local = track(2, "Mi canción", "Artista Local", TrackSource.LOCAL)

    @Test
    fun `a youtube song is shared with its YouTube Music link`() {
        assertEquals("Rosas — La Oreja de Van Gogh\nhttps://music.youtube.com/watch?v=abcdefghijk", SharedMusic.songText(online))
    }

    @Test
    fun `a song without its own link is shared with a search by title and artist`() {
        assertEquals("https://music.youtube.com/search?q=Mi+canci%C3%B3n+%E2%80%94+Artista+Local", SharedMusic.songLink(local))
    }

    @Test
    fun `a shared song is read back with its title, artist and id`() {
        val shared = SharedMusic.parse(SharedMusic.songText(online))

        assertEquals(SharedMusic.Shared(null, listOf(SharedMusic.Song("Rosas", "La Oreja de Van Gogh", "abcdefghijk"))), shared)
    }

    @Test
    fun `a shared playlist is read back with its name and every song`() {
        val text = SharedMusic.playlistText("Para el viaje", listOf(online, local), "2 canciones") { "" }

        val shared = SharedMusic.parse(text)

        assertEquals("Para el viaje", shared?.name)
        assertEquals(
            listOf(
                SharedMusic.Song("Rosas", "La Oreja de Van Gogh", "abcdefghijk"),
                SharedMusic.Song("Mi canción", "Artista Local", null),
            ),
            shared?.songs,
        )
    }

    @Test
    fun `a bare YouTube Music link is a song without title, and a playlist link is not a shared song`() {
        assertEquals(
            listOf(SharedMusic.Song("", "", "abcdefghijk")),
            SharedMusic.parse("https://music.youtube.com/watch?v=abcdefghijk&si=xyz")?.songs,
        )
        assertNull(SharedMusic.parse("https://music.youtube.com/playlist?list=PLabcdefghijkl"))
        assertNull(SharedMusic.parse("hola, ¿cómo estás?"))
    }

    @Test
    fun `very long playlists list the first songs and count the rest`() {
        val many = (1L..205L).map { track(it, "Canción $it", "Alguien", sourceId = "id%09d".format(it)) }

        val text = SharedMusic.playlistText("Todas", many, "205 canciones") { "…y $it más" }

        assertEquals(200, SharedMusic.parse(text)?.songs?.size)
        assertEquals("…y 5 más", text.lines().last())
    }
}
