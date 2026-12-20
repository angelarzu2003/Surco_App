package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRescueTest {
    private fun track(id: String, title: String, artist: String) = RemoteTrack(TrackSource.YOUTUBE, id, title, artist, durationMs = 0)

    @Test
    fun `videos are only asked for when no song has what was searched`() {
        // Lo que dio YouTube Music en México con "Blue Cheese Mulasaki Ima" (16/12): otras canciones del mismo género.
        val missed = listOf(track("a", "The 1", "muque"), track("b", "ミッドナイトブルー - Midnight Blue", "Seya"))
        assertTrue(SearchRescue.needsVideos("Blue Cheese Mulasaki Ima", missed))

        val found = missed + track("c", "ブルーチーズ - Blue Cheese", "Mulasaki Ima")
        assertFalse(SearchRescue.needsVideos("Blue Cheese Mulasaki Ima", found))
        assertFalse(SearchRescue.needsVideos("blue cheese", found))
        assertFalse(SearchRescue.needsVideos("Mulasaki Ima", found))
    }

    @Test
    fun `only the first videos go in, alternating with the first songs`() {
        val songs = (1..5).map { track("s$it", "Song $it", "A") }
        val videos = (1..5).map { track("v$it", "Video $it", "B") }
        val mixed = SearchRescue.withVideos(songs, videos, limit = 20)
        assertEquals(listOf("v1", "s1", "v2", "s2", "v3", "s3", "s4", "s5"), mixed.map { it.sourceId })
        assertEquals(listOf("v1", "s1", "v2"), SearchRescue.withVideos(songs, videos, limit = 3).map { it.sourceId })
        // La misma canción en las dos listas va una sola vez.
        val repeated = listOf(videos[0], songs[0], videos[2])
        assertEquals(listOf("v1", "s1", "s2", "v3", "s3", "s4", "s5"), SearchRescue.withVideos(songs, repeated, 20).map { it.sourceId })
    }

    @Test
    fun `without videos the songs stay as they were`() {
        val songs = (1..4).map { track("s$it", "Song $it", "A") }
        assertEquals(songs, SearchRescue.withVideos(songs, emptyList(), limit = 20))
    }
}
