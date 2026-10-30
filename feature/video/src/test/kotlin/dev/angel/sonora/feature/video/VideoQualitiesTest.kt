package dev.angel.sonora.feature.video

import dev.angel.sonora.core.domain.model.VideoStream
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoQualitiesTest {

    private fun stream(height: Int, codec: String, fps: Int = 30) = VideoStream(height, fps, codec, "u$height$codec$fps", null)

    private val streams = listOf(
        stream(2160, "vp9"),
        stream(2160, "av01.0.12M.08"),
        stream(1080, "vp9"),
        stream(1080, "avc1.640028"),
        stream(1080, "avc1.64002a", fps = 60),
        stream(720, "avc1.4d401f"),
        stream(144, "avc1.4d400c"),
    )

    @Test
    fun `one option per resolution, H264 first, only what the phone decodes`() {
        val options = VideoQualities.options(streams) { !it.codec.startsWith("av01") }
        assertEquals(listOf("2160p", "1080p60", "1080p", "720p", "144p"), options.map { it.label })
        assertEquals("vp9", options[0].codec)
        assertEquals("avc1.640028", options[2].codec)
    }

    @Test
    fun `auto picks the best that fits, or the smallest`() {
        val options = VideoQualities.options(streams) { true }
        assertEquals("1080p60", VideoQualities.auto(options, 1080)?.label)
        assertEquals("144p", VideoQualities.auto(options, 480)?.label)
        assertEquals("144p", VideoQualities.auto(options, 100)?.label)
        assertEquals("720p", VideoQualities.closest(options, 720)?.label)
    }
}
