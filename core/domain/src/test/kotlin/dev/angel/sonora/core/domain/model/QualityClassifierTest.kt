package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class QualityClassifierTest {

    @Test
    fun `lossless with 24 bit or more than 48 kHz is Hi-Res`() {
        assertEquals(QualityLevel.HI_RES, QualityClassifier.classify(AudioCodec.FLAC, 24, 96_000, null))
        assertEquals(QualityLevel.HI_RES, QualityClassifier.classify(AudioCodec.FLAC, 16, 88_200, null))
        assertEquals(QualityLevel.HI_RES, QualityClassifier.classify(AudioCodec.WAV, 24, 44_100, null))
    }

    @Test
    fun `CD quality lossless is Lossless`() {
        assertEquals(QualityLevel.LOSSLESS, QualityClassifier.classify(AudioCodec.FLAC, 16, 44_100, 900))
        assertEquals(QualityLevel.LOSSLESS, QualityClassifier.classify(AudioCodec.ALAC, null, null, null))
    }

    @Test
    fun `lossy is ranked by bitrate`() {
        assertEquals(QualityLevel.HIGH, QualityClassifier.classify(AudioCodec.MP3, null, 44_100, 320))
        assertEquals(QualityLevel.HIGH, QualityClassifier.classify(AudioCodec.AAC, null, null, 256))
        assertEquals(QualityLevel.STANDARD, QualityClassifier.classify(AudioCodec.MP3, null, null, 230))
        assertEquals(QualityLevel.LOW, QualityClassifier.classify(AudioCodec.MP3, null, null, 140))
        assertEquals(QualityLevel.LOW, QualityClassifier.classify(AudioCodec.MP3, null, null, 128))
        assertEquals(QualityLevel.UNKNOWN, QualityClassifier.classify(AudioCodec.MP3, null, null, null))
    }

    @Test
    fun `each codec is ranked by what it sounds like per kbps`() {
        // Lo que dio YouTube en el emulador (itag 251, lo mejor sin Premium): salía "Opus · 131 kbps · Baja".
        listOf(128, 131, 141, 151, 160).forEach {
            assertEquals("Opus $it", QualityLevel.HIGH, QualityClassifier.classify(AudioCodec.OPUS, null, 48_000, it))
        }
        assertEquals(QualityLevel.STANDARD, QualityClassifier.classify(AudioCodec.OPUS, null, 48_000, 70))
        assertEquals(QualityLevel.LOW, QualityClassifier.classify(AudioCodec.OPUS, null, 48_000, 50))
        assertEquals(QualityLevel.HIGH, QualityClassifier.classify(AudioCodec.AAC, null, 44_100, 192))
        assertEquals(QualityLevel.STANDARD, QualityClassifier.classify(AudioCodec.AAC, null, 44_100, 128))
        assertEquals(QualityLevel.LOW, QualityClassifier.classify(AudioCodec.AAC, null, 44_100, 96))
        // MP3 sigue con la tabla del plan.
        assertEquals(QualityLevel.LOW, QualityClassifier.classify(AudioCodec.MP3, null, 44_100, 128))
    }

    @Test
    fun `variable bitrate slightly under the nominal value keeps its level`() {
        assertEquals(QualityLevel.HIGH, QualityClassifier.classify(AudioCodec.AAC, null, 44_100, 240))
        assertEquals(QualityLevel.STANDARD, QualityClassifier.classify(AudioCodec.MP3, null, 44_100, 150))
        assertEquals(160, QualityClassifier.nominalKbps(151))
        assertEquals(200, QualityClassifier.nominalKbps(200))
        assertEquals(320, QualityClassifier.nominalKbps(320))
    }

    @Test
    fun `codec is read from the mime type`() {
        assertEquals(AudioCodec.FLAC, AudioCodec.fromMimeType("audio/flac"))
        assertEquals(AudioCodec.MP3, AudioCodec.fromMimeType("audio/mpeg"))
        assertEquals(AudioCodec.AAC, AudioCodec.fromMimeType("audio/mp4"))
        assertEquals(AudioCodec.OPUS, AudioCodec.fromMimeType("audio/ogg; codecs=opus"))
        assertEquals(AudioCodec.WAV, AudioCodec.fromMimeType("audio/x-wav"))
        assertEquals(AudioCodec.OTHER, AudioCodec.fromMimeType(null))
    }

    @Test
    fun `bitrate is estimated from size and duration`() {
        // 4 min a 320 kbps ≈ 9.6 MB
        assertEquals(320, QualityClassifier.estimateBitrateKbps(9_600_000, 240_000))
        assertEquals(null, QualityClassifier.estimateBitrateKbps(null, 240_000))
        assertEquals(null, QualityClassifier.estimateBitrateKbps(1000, 0))
    }
}
