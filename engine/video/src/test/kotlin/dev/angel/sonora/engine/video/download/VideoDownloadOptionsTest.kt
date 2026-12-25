package dev.angel.sonora.engine.video.download

import dev.angel.sonora.core.domain.model.AudioKind
import dev.angel.sonora.core.domain.model.VideoAudio
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VideoDownloadOptionsTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private fun video(height: Int, codec: String, kbps: Int, size: Long? = null) =
        VideoStream(height, 30, codec, "v$height$codec", null, kbps, size)

    private fun audio(mime: String, track: String, kind: AudioKind, kbps: Int, size: Long? = null) =
        VideoAudio("a$mime$track", mime, kbps, track, track, kind, sizeBytes = size)

    private val originalOpus = audio("audio/webm", "es", AudioKind.ORIGINAL, 160, size = 40_000_000)
    private val originalAac = audio("audio/mp4", "es", AudioKind.ORIGINAL, 128, size = 40_000_000)
    private val dubAac = audio("audio/mp4", "en", AudioKind.DUBBED, 128, size = 40_000_000)

    // Tamaños reales de un video de 41.6 min (medidos el 10/12): el pico de YouTube daría 6.8 GB en 1440p.
    private val details = VideoDetails(
        id = "x",
        title = "Video",
        channel = "Canal",
        durationMs = 2_496_000,
        description = "",
        thumbnailUrl = null,
        views = null,
        streams = listOf(
            video(1440, "av01.0.12M.08", 24_200, size = 1_420_000_000),
            video(1440, "vp9", 21_600, size = 1_590_000_000),
            video(1080, "avc1.640028", 4_900, size = 880_000_000),
            video(1080, "vp9", 8_300, size = 560_000_000),
            video(720, "av01.0.05M.08", 1_000, size = 200_000_000),
        ),
        audio = originalOpus,
        muxed = null,
        hlsUrl = null,
        related = emptyList(),
        audioTracks = listOf(originalOpus),
        allAudio = listOf(originalOpus, originalAac, dubAac),
    )

    @Test
    fun `each quality uses its lightest format with the exact size`() {
        val options = VideoDownloadOptions.options(details, listening = originalOpus)
        // Sin AV1: 1440p en VP9; 1080p también en VP9 (pesa menos que H.264); 720p solo en AV1 no se puede.
        assertEquals(listOf("1440p" to "vp9", "1080p" to "vp9"), options.map { it.video.label to it.video.codec })
        assertTrue(options.all { it.webm && it.exactSize })
        assertEquals(1_630_000_000L, options[0].sizeBytes)
        assertEquals(600_000_000L, options[1].sizeBytes)
    }

    @Test
    fun `with AV1 the phone gets the smaller MP4`() {
        val options = VideoDownloadOptions.options(details, listening = originalOpus, av1 = true)
        val chosen = options.map { it.video.label to it.video.codec.take(4) }
        assertEquals(listOf("1440p" to "av01", "1080p" to "vp9", "720p" to "av01"), chosen)
        assertFalse(options[0].webm)
        assertEquals(originalAac, options[0].audio)
        assertEquals(1_460_000_000L, options[0].sizeBytes)
    }

    @Test
    fun `without exact sizes it is an upper bound from the bitrate`() {
        val noSizes = details.copy(
            streams = listOf(video(1080, "avc1.640028", 4_000), video(1080, "vp9", 3_000)),
            allAudio = listOf(audio("audio/webm", "es", AudioKind.ORIGINAL, 160), audio("audio/mp4", "es", AudioKind.ORIGINAL, 128)),
            durationMs = 60_000,
        )
        val option = VideoDownloadOptions.options(noSizes, listening = null).single()
        // Sin tamaños no se puede comparar: el primero que se puede unir (VP9 antes que H.264).
        assertEquals("vp9", option.video.codec)
        assertFalse(option.exactSize)
        // (3000 + 160) kbps × 60 s / 8 = 23.7 MB.
        assertEquals(23_700_000L, option.sizeBytes)
    }

    @Test
    fun `two videos with the same title do not overwrite each other`() {
        val folder = temporary.root
        assertEquals("Concierto.mp4", VideoDownloadWorker.freeName(folder, "Concierto.mp4").name)
        File(folder, "Concierto.mp4").createNewFile()
        File(folder, "Concierto (1).mp4").createNewFile()
        assertEquals("Concierto (2).mp4", VideoDownloadWorker.freeName(folder, "Concierto.mp4").name)
    }

    @Test
    fun `the download keeps the dub being listened to when that format has it`() {
        val listening = audio("audio/webm", "en", AudioKind.DUBBED, 160)
        val options = VideoDownloadOptions.options(details, listening = listening, av1 = true)
        assertEquals(dubAac, options.first { !it.webm }.audio)
        // En WebM no hay doblaje al inglés: se usa la original.
        assertEquals(originalOpus, options.first { it.webm }.audio)
    }
}
