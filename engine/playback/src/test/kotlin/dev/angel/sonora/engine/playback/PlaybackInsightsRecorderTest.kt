package dev.angel.sonora.engine.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import dev.angel.sonora.core.testing.FakeDiagnostics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class PlaybackInsightsRecorderTest {

    private val log = FakeDiagnostics()
    private val recorder = PlaybackInsightsRecorder(log)

    @Test
    fun `effects go to the report every time and to the log only when they change`() {
        recorder.effects(active = true, normalizationDb = 4.2f)
        recorder.effects(active = true, normalizationDb = 4.2f)
        recorder.effects(active = false, normalizationDb = null)

        assertEquals(
            listOf("efectos encendidos, normalización +4.2 dB", "efectos apagados, normalización apagada"),
            log.events.map {
                it.second
            },
        )
        val audio = recorder.audio()
        assertEquals(false, audio.effectsActive)
        assertEquals(null, audio.normalizationDb)
    }

    @Test
    fun `the bits that arrive whole, a float carries 24`() {
        assertEquals(16, PlaybackInsightsRecorder.bits(C.ENCODING_PCM_16BIT))
        assertEquals(24, PlaybackInsightsRecorder.bits(C.ENCODING_PCM_FLOAT))
        assertEquals(32, PlaybackInsightsRecorder.bits(C.ENCODING_PCM_32BIT))
        assertEquals("comprimida al chip", null, PlaybackInsightsRecorder.bits(C.ENCODING_OPUS))
    }

    @Test
    fun `formats are described in words the report can be read with`() {
        val opus = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_OPUS).setSampleRate(48_000).setChannelCount(2)
            .setAverageBitrate(160_000).build()
        assertEquals("audio/opus · 48000 Hz · 2 canales · 160 kbps", PlaybackInsightsRecorder.describe(opus))
        assertEquals("PCM coma flotante", PlaybackInsightsRecorder.encoding(C.ENCODING_PCM_FLOAT))
        assertEquals("PCM 16 bits", PlaybackInsightsRecorder.encoding(C.ENCODING_PCM_16BIT))
        assertTrue(PlaybackInsightsRecorder.encoding(-7).contains("-7"))
    }
}
