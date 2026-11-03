package dev.angel.sonora.core.data.library

import dev.angel.sonora.core.domain.model.Duplicates
import dev.angel.sonora.core.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicatesTest {

    @Test
    fun `the same song twice is a group, best copy first, a live version is not a copy`() {
        val mp3 =
            testTrack(
                1,
                title = "Glimpse of Us",
                artist = "Joji",
                durationMs = 233_000,
                mimeType = "audio/mpeg",
                bitDepth = null,
                bitrateKbps = 128,
            )
        val flac = testTrack(2, title = "Glimpse of us ", artist = "JOJI", durationMs = 234_000)
        val live = testTrack(3, title = "Glimpse of Us", artist = "Joji", durationMs = 260_000)
        val other = testTrack(4, title = "Run", artist = "Joji")
        val groups = Duplicates.find(listOf(mp3, live, other, flac))
        assertEquals(listOf(listOf(flac, mp3)), groups)
    }
}
