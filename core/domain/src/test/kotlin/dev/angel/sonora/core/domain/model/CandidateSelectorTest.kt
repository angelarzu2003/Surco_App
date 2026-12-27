package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateSelectorTest {

    private fun option(mime: String, kbps: Int? = null, bits: Int? = null, rate: Int? = null) =
        StreamCandidate(ProviderId.JAMENDO, "https://x/$mime/$kbps/$bits/$rate", mime, kbps, rate, bits)

    private val hiRes = option("audio/flac", bits = 24, rate = 96_000)
    private val cd = option("audio/flac", bits = 16, rate = 44_100)
    private val opus160 = option("audio/webm; codecs=\"opus\"", kbps = 160)
    private val aac256 = option("audio/mp4", kbps = 256)
    private val mp3320 = option("audio/mpeg", kbps = 320)
    private val opus70 = option("audio/webm; codecs=\"opus\"", kbps = 70)
    private val all = listOf(opus70, cd, mp3320, hiRes, aac256, opus160)

    private fun pick(profile: QualityProfile, metered: Boolean = false, from: List<StreamCandidate> = all) =
        CandidateSelector.pick(from, profile, metered)

    @Test
    fun `maximum takes hi-res`() = assertEquals(hiRes, pick(QualityProfile.MAX))

    @Test
    fun `high prefers CD-quality lossless over hi-res`() = assertEquals(cd, pick(QualityProfile.HIGH))

    @Test
    fun `high without lossless takes the best lossy`() =
        assertEquals(mp3320, pick(QualityProfile.HIGH, from = listOf(opus160, mp3320, opus70)))

    @Test
    fun `high takes the hi-res when it is the only lossless one, but not on mobile data`() {
        val concert = listOf(option("audio/flac", bits = 24), mp3320)
        assertEquals(concert.first(), pick(QualityProfile.HIGH, from = concert))
        assertEquals(mp3320, pick(QualityProfile.HIGH, metered = true, from = concert))
        assertEquals("con datos, si no hay otra cosa", hiRes, pick(QualityProfile.HIGH, metered = true, from = listOf(hiRes)))
    }

    @Test
    fun `balanced stays at or under 256 kbps`() = assertEquals(aac256, pick(QualityProfile.BALANCED))

    @Test
    fun `saver stays at or under 128 kbps`() = assertEquals(opus70, pick(QualityProfile.SAVER))

    @Test
    fun `saver with only heavy options takes the lightest lossy`() =
        assertEquals(opus160, pick(QualityProfile.SAVER, from = listOf(hiRes, mp3320, opus160)))

    @Test
    fun `automatic is high on wifi and balanced on mobile data`() {
        assertEquals(cd, pick(QualityProfile.AUTO, metered = false))
        assertEquals(aac256, pick(QualityProfile.AUTO, metered = true))
    }

    @Test
    fun `an empty list has nothing to pick`() = assertNull(pick(QualityProfile.MAX, from = emptyList()))
}
