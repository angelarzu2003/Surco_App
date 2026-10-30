package dev.angel.sonora.feature.video.download

import dev.angel.sonora.core.domain.model.AudioKind
import dev.angel.sonora.core.domain.model.VideoAudio
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoStream
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoDownloadOptionsTest {

    private fun video(height: Int, codec: String, kbps: Int) = VideoStream(height, 30, codec, "v$height$codec", null, kbps)

    private fun audio(mime: String, track: String, kind: AudioKind, kbps: Int) =
        VideoAudio("a$mime$track", mime, kbps, track, track, kind)

    private val originalOpus = audio("audio/webm", "es", AudioKind.ORIGINAL, 160)
    private val originalAac = audio("audio/mp4", "es", AudioKind.ORIGINAL, 128)
    private val dubAac = audio("audio/mp4", "en", AudioKind.DUBBED, 128)

    private val details = VideoDetails(
        id = "x",
        title = "Video",
        channel = "Canal",
        durationMs = 60_000,
        description = "",
        thumbnailUrl = null,
        views = null,
        streams = listOf(
            video(2160, "vp9", 16_000),
            video(1080, "avc1.640028", 4_000),
            video(1080, "vp9", 3_000),
            video(720, "av01.0.05M.08", 1_000),
        ),
        audio = originalOpus,
        muxed = null,
        hlsUrl = null,
        related = emptyList(),
        audioTracks = listOf(originalOpus),
        allAudio = listOf(originalOpus, originalAac, dubAac),
    )

    @Test
    fun `H264 goes to MP4 with AAC, 4K to WebM with Opus, and AV1 is left out`() {
        val options = VideoDownloadOptions.options(details, listening = originalOpus)
        assertEquals(listOf("2160p" to true, "1080p" to false), options.map { it.video.label to it.webm })
        assertEquals(originalOpus, options[0].audio)
        assertEquals(originalAac, options[1].audio)
        // 1080p: (4000 + 128) kbps × 60 s / 8 / 1000 ≈ 30 MB.
        assertEquals(30L, options[1].sizeMb)
    }

    @Test
    fun `the download keeps the dub being listened to when that format has it`() {
        val options = VideoDownloadOptions.options(details, listening = audio("audio/webm", "en", AudioKind.DUBBED, 160))
        assertEquals(dubAac, options.first { !it.webm }.audio)
        // En WebM no hay doblaje al inglés: se usa la original.
        assertEquals(originalOpus, options.first { it.webm }.audio)
    }
}
