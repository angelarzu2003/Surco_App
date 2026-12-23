package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingSettingsTest {

    @Test
    fun `printing the settings never shows keys, tokens or service addresses`() {
        val settings = StreamingSettings(
            jamendoClientId = "jam-secret-1",
            acoustIdKey = "acoust-secret-2",
            ytDlpUrl = "https://mi-pc.tailnet.ts.net",
            ytDlpToken = "token-secret-3",
            ytDlpPins = setOf("sha256/pin-4"),
        )
        val text = settings.toString() + AppSettings(streaming = settings).toString()
        listOf("jam-secret-1", "acoust-secret-2", "mi-pc", "token-secret-3", "pin-4").forEach { secret ->
            assertFalse("Se ve $secret", secret in text)
        }
        assertTrue("acoustId=true" in text)
    }
}
