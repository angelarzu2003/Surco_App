package dev.angel.sonora.core.data.playlist

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverSampleSizeTest {
    @Test
    fun `large photos are decoded at a fraction of their size but never below 1024 px`() {
        assertEquals(1, FilePlaylistCoverStore.sampleSize(800, 600))
        assertEquals(1, FilePlaylistCoverStore.sampleSize(2000, 1500))
        assertEquals(2, FilePlaylistCoverStore.sampleSize(3000, 2000))
        assertEquals(4, FilePlaylistCoverStore.sampleSize(4096, 4096))
        assertEquals(8, FilePlaylistCoverStore.sampleSize(12_000, 9_000))
    }
}
