package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WantedFormatTest {

    private val opus = WantedFormat("audio/webm; codecs=\"opus\"", kbps = 160, bits = 0)

    private fun option(mime: String, kbps: Int? = null, bits: Int? = null) =
        StreamCandidate(ProviderId.NEWPIPE, "https://a.example/$kbps", mime, bitrateKbps = kbps, bitDepth = bits)

    @Test
    fun `a chosen Opus is never swapped for AAC`() {
        assertNull(opus.closest(listOf(option("audio/mp4; codecs=\"mp4a.40.2\"", 129))))
        assertFalse(opus.accepts(option("audio/mp4", 129)))
    }

    @Test
    fun `the same format written another way is still the chosen one`() {
        assertTrue(opus.accepts(option("audio/webm", 160)))
        assertTrue(WantedFormat("audio/mp4", 128, 0).accepts(option("audio/mp4; codecs=\"mp4a.40.2\"", 129)))
    }

    @Test
    fun `the closest bitrate and bits win`() {
        val options = listOf(option("audio/webm", 48), option("audio/webm", 152), option("audio/webm", 70))
        assertEquals(152, opus.closest(options)?.bitrateKbps)
        assertEquals(48, opus.copy(kbps = 50).closest(options)?.bitrateKbps)
        val flac = WantedFormat("audio/flac", 0, 16)
        assertEquals(16, flac.closest(listOf(option("audio/flac", bits = 24), option("audio/flac", bits = 16)))?.bitDepth)
    }

    @Test
    fun `the reason names the format`() {
        assertEquals("No se consiguió en Opus", FormatUnavailableException(opus).message)
    }
}
