package dev.angel.sonora.engine.playback.silence

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(UnstableApi::class)
class PcmShapeTest {
    @Test
    fun `decoded audio and wav files have a shape`() {
        val shape = PcmShape.of(format(MimeTypes.AUDIO_RAW, C.ENCODING_PCM_24BIT))

        assertEquals(6, shape?.frameBytes)
        assertEquals(48_000, shape?.sampleRate)
    }

    @Test
    fun `compressed audio has none, even when it says its bits`() {
        assertNull(PcmShape.of(format(MimeTypes.AUDIO_ALAC, C.ENCODING_PCM_16BIT)))
        assertNull(PcmShape.of(format(MimeTypes.AUDIO_MPEG, Format.NO_VALUE)))
    }

    private fun format(mime: String, encoding: Int): Format = Format.Builder()
        .setSampleMimeType(mime)
        .setPcmEncoding(encoding)
        .setChannelCount(2)
        .setSampleRate(48_000)
        .build()
}
