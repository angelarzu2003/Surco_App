package dev.angel.sonora.core.domain.streaming

import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VersionDownloadTest {

    private val opus160 = option("v1", OPUS, kbps = 151)
    private val opus70 = option("v1", OPUS, kbps = 68)
    private val aac = option("v1", "audio/mp4; codecs=\"mp4a.40.2\"", kbps = 129)
    private val other = option("v2", OPUS, kbps = 151)
    private val options = listOf(opus160, aac, opus70, other)

    @Test
    fun `only the version that was asked for says it is downloading`() {
        val downloads = listOf(download("v1", DownloadState.RUNNING, bytes = 42, total = 100))

        val versions = versionDownloads(options, downloads, listOf(request(running = true)))

        assertEquals(mapOf(opus160 to VersionDownload.Running(0.42f)), versions)
    }

    @Test
    fun `the source may give other numbers for the same format`() {
        val downloads = listOf(download("v1", DownloadState.QUEUED))

        assertEquals(setOf(opus160), versionDownloads(options, downloads, listOf(request(kbps = 160))).keys)
        assertEquals(setOf(opus70), versionDownloads(options, downloads, listOf(request(kbps = 72))).keys)
        assertEquals("ninguna se parece", setOf<QualityOption>(), versionDownloads(options, downloads, listOf(request(kbps = 320))).keys)
    }

    @Test
    fun `the one on the phone stays marked while another format comes down`() {
        // Con el archivo de antes guardado, la descarga sigue "lista": no se sabe cuánto va la nueva.
        val downloads = listOf(download("v1", DownloadState.DONE, bytes = 9, total = 9, file = file("audio/mp4", kbps = 129)))

        val versions = versionDownloads(options, downloads, listOf(request(running = true)))

        assertEquals(mapOf(aac to VersionDownload.Done, opus160 to VersionDownload.Running(null)), versions)
    }

    @Test
    fun `a version that could not be downloaded can be asked for again`() {
        val downloads = listOf(download("v1", DownloadState.DONE, file = file("audio/mp4", kbps = 129)))

        val versions = versionDownloads(options, downloads, listOf(request(failed = true)))

        assertEquals(mapOf(aac to VersionDownload.Done, opus160 to VersionDownload.Failed), versions)
    }

    @Test
    fun `two FLAC of the same song are told apart by their bits`() {
        val cd = option("f", "audio/flac", bits = 16)
        val studio = option("f", "audio/flac", bits = 24)
        val downloads = listOf(download("f", DownloadState.DONE, file = file("audio/flac", bits = 24, kbps = 2_900)))

        assertEquals(mapOf(studio to VersionDownload.Done), versionDownloads(listOf(cd, studio), downloads, emptyList()))
    }

    @Test
    fun `a song downloaded without choosing the format marks the one that came`() {
        val downloads = listOf(download("v2", DownloadState.DONE, file = file("audio/webm", kbps = 149)))

        assertEquals(mapOf(other to VersionDownload.Done), versionDownloads(options, downloads, emptyList()))
    }

    @Test
    fun `an old request of a deleted download says nothing`() {
        assertNull(versionDownload(null, request(failed = true)))
        assertEquals(VersionDownload.Waiting, versionDownload(download("v1", DownloadState.QUEUED), null))
        assertEquals(VersionDownload.Failed, versionDownload(download("v1", DownloadState.FAILED), null))
    }

    private fun request(kbps: Int? = 151, running: Boolean = false, failed: Boolean = false) =
        FormatRequest(TrackId("v1".hashCode().toLong()), OPUS, kbps, bitDepth = null, running = running, failed = failed)

    private fun option(id: String, mime: String, kbps: Int? = null, bits: Int? = null) = QualityOption(
        remote = RemoteTrack(TrackSource.YOUTUBE, id, "Song", "Artist", durationMs = 180_000),
        title = "Song",
        artist = "Artist",
        candidate = StreamCandidate(ProviderId.NEWPIPE, "https://a.example/$id/$kbps/$bits", mime, bitrateKbps = kbps, bitDepth = bits),
        sizeBytes = null,
        sizeEstimated = false,
    )

    private fun file(mime: String, kbps: Int? = null, bits: Int? = null) =
        DownloadedFile("/a", mime, sizeBytes = 9, bitrateKbps = kbps, sampleRateHz = null, bitDepth = bits)

    private fun download(id: String, state: DownloadState, bytes: Long = 0, total: Long? = null, file: DownloadedFile? = null) =
        Download(track(id), state, bytes, total, provider = null, createdAtMs = 0, file = file)

    private fun track(id: String) = Track(
        id = TrackId(id.hashCode().toLong()),
        source = TrackSource.YOUTUBE,
        uri = RemoteTrack.remoteUri(TrackSource.YOUTUBE, id),
        title = "Song",
        artist = "Artist",
        album = "",
        albumId = null,
        durationMs = 180_000,
        trackNumber = null,
        year = null,
        genre = null,
        folder = null,
        mimeType = null,
        bitrateKbps = null,
        sampleRateHz = null,
        bitDepth = null,
        sizeBytes = null,
        artworkUri = null,
        dateAddedEpochSec = 0,
        liked = false,
    )

    private companion object {
        const val OPUS = "audio/webm; codecs=\"opus\""
    }
}
