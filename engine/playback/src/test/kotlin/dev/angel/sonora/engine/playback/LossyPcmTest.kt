package dev.angel.sonora.engine.playback

import android.media.AudioFormat
import android.media.MediaFormat
import androidx.media3.common.MimeTypes
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LossyPcmTest {

    private fun asked(mime: String, encoding: Int? = AudioFormat.ENCODING_PCM_FLOAT): MediaFormat =
        MediaFormat.createAudioFormat(mime, 48_000, 2).apply { encoding?.let { setInteger(MediaFormat.KEY_PCM_ENCODING, it) } }

    private fun MediaFormat.encoding(): Int = getInteger(MediaFormat.KEY_PCM_ENCODING)

    @Test
    fun `opus, aac, mp3 and vorbis asked for float are decoded in 16 bits`() {
        listOf(MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_VORBIS).forEach { mime ->
            assertEquals(mime, AudioFormat.ENCODING_PCM_16BIT, LossyPcm.adjust(asked(mime), mime).encoding())
        }
    }

    @Test
    fun `other formats keep float output as before`() {
        listOf(MimeTypes.AUDIO_ALAC, MimeTypes.AUDIO_RAW, MimeTypes.AUDIO_E_AC3).forEach { mime ->
            assertEquals(mime, AudioFormat.ENCODING_PCM_FLOAT, LossyPcm.adjust(asked(mime), mime).encoding())
        }
    }

    @Test
    fun `nothing is added when float was not asked`() {
        assertFalse(
            LossyPcm.adjust(asked(MimeTypes.AUDIO_OPUS, encoding = null), MimeTypes.AUDIO_OPUS).containsKey(MediaFormat.KEY_PCM_ENCODING),
        )
        val asked16 = asked(MimeTypes.AUDIO_AAC, AudioFormat.ENCODING_PCM_16BIT)
        assertEquals(AudioFormat.ENCODING_PCM_16BIT, LossyPcm.adjust(asked16, MimeTypes.AUDIO_AAC).encoding())
    }
}
