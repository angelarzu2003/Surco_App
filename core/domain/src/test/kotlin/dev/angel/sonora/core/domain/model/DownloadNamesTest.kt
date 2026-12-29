package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNamesTest {

    @Test
    fun `the sound of YouTube is saved with a music name, not with a video one`() {
        val extension = DownloadNames.extensionFor("audio/webm; codecs=\"opus\"")
        assertEquals("youtube_20zVdUxZdwg.mka", DownloadNames.saved("youtube_20zVdUxZdwg.$extension"))
        assertTrue(DownloadNames.isDownload("youtube_20zVdUxZdwg.mka"))
        // Al reinstalar, el tipo sale del nombre: el de hoy y el de antes dicen lo mismo.
        assertEquals("audio/webm", DownloadNames.mimeFor("mka"))
        assertEquals("audio/webm", DownloadNames.mimeFor("webm"))
    }

    @Test
    fun `only a download changes its name, and only once`() {
        assertEquals("youtube_a-b_c.mka", DownloadNames.saved("youtube_a-b_c.webm"))
        listOf("youtube_abc.mka", "jamendo_77.flac", "youtube_abc.webm.senc", "mi video.webm").forEach {
            assertEquals(it, DownloadNames.saved(it))
        }
    }
}
