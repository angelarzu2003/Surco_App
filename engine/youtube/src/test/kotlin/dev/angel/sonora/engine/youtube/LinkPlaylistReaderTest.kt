package dev.angel.sonora.engine.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Los enlaces tal como los comparten YouTube Music y Spotify. */
class LinkPlaylistReaderTest {

    @Test
    fun `youtube and youtube music playlist links`() {
        assertEquals(
            "PLyHz0hpbtCCEuY0QMW-QtBS35AjvHNFM1",
            LinkPlaylistReader.youtubeListId("https://music.youtube.com/playlist?list=PLyHz0hpbtCCEuY0QMW-QtBS35AjvHNFM1&si=x1"),
        )
        assertEquals("PLabcdefghij", LinkPlaylistReader.youtubeListId("https://www.youtube.com/watch?v=abc&list=PLabcdefghij"))
        assertNull(LinkPlaylistReader.youtubeListId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(LinkPlaylistReader.youtubeListId("https://evil.example/playlist?list=PLabcdefghij"))
    }

    @Test
    fun `spotify playlist links`() {
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            LinkPlaylistReader.spotifyPlaylistId("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc"),
        )
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            LinkPlaylistReader.spotifyPlaylistId("https://open.spotify.com/intl-es/playlist/37i9dQZF1DXcBWIGoYBM5M"),
        )
        assertNull(LinkPlaylistReader.spotifyPlaylistId("https://open.spotify.com/track/2sFepQNyl1WjpROruP8bJ0"))
    }
}
