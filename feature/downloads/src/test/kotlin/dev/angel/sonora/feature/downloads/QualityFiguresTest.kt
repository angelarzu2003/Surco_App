package dev.angel.sonora.feature.downloads

import dev.angel.sonora.core.domain.model.AudioCodec
import org.junit.Assert.assertEquals
import org.junit.Test

class QualityFiguresTest {

    @Test
    fun `each part is as wide as its share`() {
        assertEquals(listOf(24f, 0f, 72f), partWidths(listOf(1, 0, 3), width = 98f, gap = 2f, min = 4f))
    }

    @Test
    fun `a tiny share is still visible and the bar never grows`() {
        val widths = partWidths(listOf(1, 1, 998), width = 104f, gap = 2f, min = 4f)

        assertEquals(listOf(4f, 4f, 92f), widths)
        assertEquals(104f, widths.sum() + 2 * 2f, 0.01f)
    }

    @Test
    fun `without songs there are no parts`() {
        assertEquals(listOf(0f, 0f), partWidths(listOf(0, 0), width = 100f, gap = 2f, min = 4f))
    }

    @Test
    fun `formats are told in the few words needed to compare them`() {
        assertEquals("MP3 128", shortFormat(AudioCodec.MP3, kbps = 128, bits = null, hz = 44_100))
        assertEquals("Opus 160", shortFormat(AudioCodec.OPUS, kbps = 160, bits = null, hz = 48_000))
        assertEquals("FLAC 16/44", shortFormat(AudioCodec.FLAC, kbps = 900, bits = 16, hz = 44_100))
        assertEquals("FLAC 24/96", shortFormat(AudioCodec.FLAC, kbps = null, bits = 24, hz = 96_000))
        assertEquals("FLAC", shortFormat(AudioCodec.FLAC, kbps = 900, bits = null, hz = null))
        assertEquals("MP3", shortFormat(AudioCodec.MP3, kbps = null, bits = null, hz = null))
        assertEquals("128", shortFormat(AudioCodec.OTHER, kbps = 128, bits = null, hz = null))
    }
}
