package dev.angel.sonora.core.domain.streaming

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImprovableSongTest {

    private val hiRes = option("audio/flac", bits = 24)
    private val lossless = option("audio/flac", bits = 16)
    private val opus = option("audio/webm; codecs=\"opus\"", kbps = 150)

    @Test
    fun `without a limit it takes the highest quality found`() {
        assertEquals(hiRes, song(hiRes, lossless, opus).best())
    }

    @Test
    fun `with a limit it takes the highest one that does not go over`() {
        assertEquals(lossless, song(hiRes, lossless, opus).best(QualityLevel.LOSSLESS))
        assertEquals(opus, song(hiRes, lossless, opus).best(QualityLevel.HIGH))
        assertEquals(opus, song(hiRes, opus).best(QualityLevel.LOSSLESS))
    }

    @Test
    fun `when everything goes over the limit it takes the closest`() {
        assertEquals(lossless, song(hiRes, lossless).best(QualityLevel.HIGH))
    }

    @Test
    fun `it can be asked for until it starts, and again if it failed`() {
        assertTrue(song(opus).available)
        assertTrue(song(opus).copy(version = VersionDownload.Failed).available)
        assertFalse(song(opus).copy(version = VersionDownload.Waiting).available)
        assertFalse(song(opus).copy(version = VersionDownload.Running(null)).available)
    }

    @Test
    fun `only lossy music can improve`() {
        assertEquals(listOf(QualityLevel.HIGH, QualityLevel.STANDARD, QualityLevel.LOW), QualityLevel.entries.filter { it.canImprove })
    }

    private fun song(vararg options: QualityOption) = ImprovableSong(TRACK, options.toList())

    private fun option(mime: String, kbps: Int? = null, bits: Int? = null) = QualityOption(
        remote = null,
        title = "Song",
        artist = "Artist",
        candidate = StreamCandidate(ProviderId.JAMENDO, "", mime, bitrateKbps = kbps, sampleRateHz = 44_100, bitDepth = bits),
        sizeBytes = null,
        sizeEstimated = false,
    )

    private companion object {
        val TRACK = Track(
            id = TrackId(1),
            source = TrackSource.LOCAL,
            uri = "content://media/1",
            title = "Song",
            artist = "Artist",
            album = "",
            albumId = null,
            durationMs = 180_000,
            trackNumber = null,
            year = null,
            genre = null,
            folder = null,
            mimeType = "audio/mpeg",
            bitrateKbps = 128,
            sampleRateHz = 44_100,
            bitDepth = null,
            sizeBytes = null,
            artworkUri = null,
            dateAddedEpochSec = 0,
            liked = false,
        )
    }
}
