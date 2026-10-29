package dev.angel.sonora.engine.playback

import dev.angel.sonora.core.domain.model.TrackId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaIdsTest {

    @Test
    fun `queue instances of the same track have different keys but the same track id`() {
        val a = MediaIds.queueInstance(TrackId(42))
        val b = MediaIds.queueInstance(TrackId(42))
        assertNotEquals(a, b)
        assertEquals(TrackId(42), MediaIds.trackId(a))
        assertEquals(TrackId(42), MediaIds.trackId(b))
    }

    @Test
    fun `browse ids round trip`() {
        assertEquals(TrackId(7), MediaIds.trackId(MediaIds.track(TrackId(7))))
        assertEquals(3L, MediaIds.playlistId(MediaIds.playlist(3)))
    }

    @Test
    fun `foreign ids are rejected`() {
        assertNull(MediaIds.trackId("playlist:3"))
        assertNull(MediaIds.trackId("track:abc"))
        assertNull(MediaIds.playlistId(MediaIds.ROOT))
    }
}
