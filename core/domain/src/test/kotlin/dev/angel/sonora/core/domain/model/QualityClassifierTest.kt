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
        assertEquals(QualityLevel.STANDARD, QualityClassifier.classify(AudioCodec.OPUS, null, null, 160))
        assertEquals(QualityLevel.STANDARD, QualityClassifier.classify(AudioCodec.MP3, null, null, 230))
        assertEquals(QualityLevel.LOW, QualityClassifier.classify(AudioCodec.MP3, null, null, 140))
        assertEquals(QualityLevel.LOW, QualityClassifier.classify(AudioCodec.MP3, null, null, 128))
        assertEquals(QualityLevel.UNKNOWN, QualityClassifier.classify(AudioCodec.MP3, null, null, null))
    }

    @Test
    fun `variable bitrate slightly under the nominal value keeps its level`() {
        // Encontrado en el emulador: un Opus de 160 kbps mide 151 kbps de promedio.
        assertEquals(QualityLevel.STANDARD, QualityClassifier.classify(AudioCodec.OPUS, null, 48_000, 151))
        assertEquals(QualityLevel.HIGH, QualityClassifier.classify(AudioCodec.AAC, null, 44_100, 240))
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
