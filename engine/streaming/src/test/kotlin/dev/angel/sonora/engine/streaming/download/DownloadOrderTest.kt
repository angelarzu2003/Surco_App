package dev.angel.sonora.engine.streaming.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadOrderTest {

    @Test
    fun `what was asked is read back from the tags`() {
        listOf(
            DownloadOrder(42, automatic = true, mime = null, kbps = 0, bits = 0),
            DownloadOrder(7, automatic = false, mime = "audio/webm; codecs=\"opus\"", kbps = 160, bits = 0),
        ).forEach { order ->
            assertEquals(order, DownloadOrder.fromTags(order.tags().toSet() + "sonora-download"))
        }
    }

    @Test
    fun `a download from an older version has no order`() {
        assertNull(DownloadOrder.fromTags(setOf("sonora-download")))
    }
}
