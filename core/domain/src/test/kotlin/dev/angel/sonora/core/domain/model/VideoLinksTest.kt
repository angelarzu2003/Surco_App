package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoLinksTest {

    @Test
    fun `every kind of video link gives its id`() {
        listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://m.youtube.com/watch?feature=share&v=dQw4w9WgXcQ&t=42",
            "https://youtu.be/dQw4w9WgXcQ?si=abc",
            "https://www.youtube.com/shorts/dQw4w9WgXcQ",
            "https://www.youtube.com/live/dQw4w9WgXcQ",
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVM",
            "Mira esto https://youtu.be/dQw4w9WgXcQ jaja",
            "dQw4w9WgXcQ",
        ).forEach { assertEquals(it, "dQw4w9WgXcQ", VideoLinks.videoId(it)) }
    }

    @Test
    fun `names and playlist links are not videos`() {
        assertNull(VideoLinks.videoId("Never gonna"))
        assertNull(VideoLinks.videoId("Despacito1"))
        assertNull(VideoLinks.videoId("despacito11"))
        assertNull(VideoLinks.videoId("https://music.youtube.com/playlist?list=PLyHz0hpbtCCEuY0QMW-QtBS35AjvHNFM1"))
    }
}
