package dev.angel.sonora.engine.youtube

import org.junit.Assert.assertEquals
import org.junit.Test

class YouTubeMusicBrowserTest {

    @Test
    fun `the album page name loses its kind prefix`() {
        assertEquals("Nectar", YouTubeMusicBrowser.albumTitle("Album – Nectar"))
        assertEquals("Glimpse of Us", YouTubeMusicBrowser.albumTitle("Single - Glimpse of Us"))
        assertEquals("In Tongues", YouTubeMusicBrowser.albumTitle("EP — In Tongues"))
        assertEquals("Nectar", YouTubeMusicBrowser.albumTitle("Nectar"))
        assertEquals("Album", YouTubeMusicBrowser.albumTitle("Album"))
    }
}
