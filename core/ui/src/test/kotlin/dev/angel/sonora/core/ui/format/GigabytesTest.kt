package dev.angel.sonora.core.ui.format

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class GigabytesTest {
    private val original = Locale.getDefault()

    @Before
    fun spanishMexico() = Locale.setDefault(Locale.forLanguageTag("es-MX"))

    @After
    fun restore() = Locale.setDefault(original)

    @Test
    fun `video sizes are always in GB`() {
        assertEquals("1.6 GB", formatGigabytes(1_630_000_000))
        assertEquals("0.3 GB", formatGigabytes(300_000_000))
        assertEquals("0.04 GB", formatGigabytes(40_000_000))
        assertEquals("7.3 GB", formatGigabytes(7_250_000_000))
    }
}
