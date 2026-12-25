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

    @Test
    fun `a song shared for surco has no youtube link and is read back`() {
        val text = SharedMusic.surcoSongText(online, "Ábrela en Surco")

        assertEquals("🎵 Rosas — La Oreja de Van Gogh\nsurco://cancion/abcdefghijk\n\nÁbrela en Surco", text)
        assertEquals(false, "youtube" in text)
        assertEquals(true, SharedMusic.hasSurcoCode(text))
        assertEquals(
            SharedMusic.Shared(null, listOf(SharedMusic.Song("Rosas", "La Oreja de Van Gogh", "abcdefghijk"))),
            SharedMusic.parse(text),
        )
    }

    @Test
    fun `a song of the phone shared for surco travels by title and artist`() {
        val shared = SharedMusic.parse(SharedMusic.surcoSongText(local, "Ábrela en Surco"))

        assertEquals(listOf(SharedMusic.Song("Mi canción", "Artista Local", null)), shared?.songs)
    }

    @Test
    fun `a playlist shared for surco carries every song in one code`() {
        val tracks =
            listOf(online, local) +
                (1..300).map { track(10L + it, "Canción $it", "Banda\t$it", sourceId = "id_${it.toString().padStart(8, '0')}") }
        val text = SharedMusic.surcoPlaylistText("Para el viaje", tracks, "302 canciones", "Guárdala en Surco") { "…y $it más" }

        assertEquals(false, "youtube" in text)
        val shared = SharedMusic.parse(text)
        assertEquals("Para el viaje", shared?.name)
        assertEquals(302, shared?.songs?.size)
        assertEquals(SharedMusic.Song("Rosas", "La Oreja de Van Gogh", "abcdefghijk"), shared?.songs?.first())
        assertEquals(SharedMusic.Song("Mi canción", "Artista Local", null), shared?.songs?.get(1))
        assertEquals(SharedMusic.Song("Canción 300", "Banda 300", "id_00000300"), shared?.songs?.last())
    }

    @Test
    fun `a broken surco code is ignored`() {
        assertNull(SharedMusic.parse("surco://lista/no-es-un-codigo"))
    }

    @Test
    fun `a link with a wrong percent does not close the app`() {
        assertEquals(listOf(SharedMusic.Song("%zz", "", null)), SharedMusic.parse("surco://cancion/?q=%zz")?.songs)
        assertEquals(listOf(SharedMusic.Song("100%", "", null)), SharedMusic.parse("https://music.youtube.com/search?q=100%")?.songs)
    }

    @Test
    fun `a list code that inflates without end is ignored`() {
        val bomb = code { out -> repeat(64) { out.write(ByteArray(1024 * 1024) { 'a'.code.toByte() }) } }

        assertNull(SharedMusic.parse("surco://lista/$bomb"))
    }

    @Test
    fun `a list code or a text with thousands of songs is cut`() {
        val many = code { out ->
            out.write("Lista".toByteArray())
            repeat(5_000) { out.write("\n\tCanción $it\tBanda".toByteArray()) }
        }
        val links = (1..5_000).joinToString("\n") { "https://youtu.be/id_${it.toString().padStart(8, '0')}" }

        assertEquals(500, SharedMusic.parse("surco://lista/$many")?.songs?.size)
        assertEquals(500, SharedMusic.parse(links)?.songs?.size)
    }

    @Test
    fun `an endless line is cut`() {
        val shared = SharedMusic.parse("a".repeat(1_000_000) + "\nhttps://youtu.be/abcdefghijk")

        assertEquals("abcdefghijk", shared?.songs?.single()?.youtubeId)
        assertEquals(2_048, shared?.songs?.single()?.title?.length)
    }

    private fun code(write: (java.io.OutputStream) -> Unit): String {
        val packed = java.io.ByteArrayOutputStream()
        java.util.zip.DeflaterOutputStream(packed).use(write)
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(packed.toByteArray())
    }
}
