package dev.angel.sonora.engine.youtube

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoDescriptionTest {

    @Test
    fun `html descriptions become plain text`() {
        val html = "The official video for &quot;Never&quot;<br><br>Out now! <a href=\"https://x.y\">x.y</a> R&amp;B<br/>Fin"
        assertEquals("The official video for \"Never\"\n\nOut now! x.y R&B\nFin", NewPipeVideoSource.plainText(html))
    }
}
