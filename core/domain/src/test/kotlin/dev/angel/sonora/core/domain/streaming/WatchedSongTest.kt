package dev.angel.sonora.core.domain.streaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchedSongTest {
    @Test
    fun `the link of a notification brings back the same song`() {
        val song = WatchedSong("Tití Me Preguntó / 100% + más", "AC/DC & Bad Bunny", 243_000)
        assertEquals(song, WatchedSong.parse(song.link()))
        assertEquals(song.copy(artist = ""), WatchedSong.parse(song.copy(artist = "").link()))
    }

    @Test
    fun `other links are not mistaken for it`() {
        assertNull(WatchedSong.parse("surco://cancion/abc"))
        assertNull(WatchedSong.parse("surco://calidad/solo-titulo"))
        assertNull(WatchedSong.parse("surco://calidad/%zz/a/1"))
    }
}
