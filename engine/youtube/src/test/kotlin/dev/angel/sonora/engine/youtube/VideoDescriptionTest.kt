package dev.angel.sonora.engine.youtube

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoDescriptionTest {

    @Test
    fun `html descriptions become plain text`() {
        val html = "The official video for &quot;Never&quot;<br><br>Out now! <a href=\"https://x.y\">x.y</a> R&amp;B<br/>Fin"
        assertEquals("The official video for \"Never\"\n\nOut now! x.y R&B\nFin", NewPipeVideoSource.plainText(html))
    }

    @Test
    fun `subtitles listed as TTML are asked as WebVTT`() {
        assertEquals(
            "https://y/api/timedtext?v=x&fmt=vtt&lang=es",
            NewPipeVideoSource.asWebVtt("https://y/api/timedtext?v=x&fmt=ttml&lang=es"),
        )
        assertEquals("https://y/api/timedtext?v=x&fmt=vtt", NewPipeVideoSource.asWebVtt("https://y/api/timedtext?v=x"))
    }

    @Test
    fun `apostrophes and numeric entities too`() {
        assertEquals("you'll be a programmer 🔗 it's", NewPipeVideoSource.plainText("you&apos;ll be a programmer &#128279; it&#x27;s"))
    }

    @Test
    fun `a number that is not a letter does not stop the video from opening`() {
        assertEquals("a b c", NewPipeVideoSource.plainText("a&#9999999; b&#x7fffffff; c"))
        assertEquals("&#99999999999;", NewPipeVideoSource.plainText("&#99999999999;"))
    }
}
