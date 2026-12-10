package dev.angel.sonora.engine.youtube

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UploadDatesTest {
    private val spanish = Locale.forLanguageTag("es-MX")

    @Test
    fun `la fecha en ingles pasa al espanol`() {
        assertEquals("hace 17 años", UploadDates.localize("17 years ago", spanish))
        assertEquals("hace 1 año", UploadDates.localize("1 year ago", spanish))
        assertEquals("hace 1 mes", UploadDates.localize("a month ago", spanish))
        assertEquals("hace 3 días", UploadDates.localize("3 days ago", spanish))
        assertEquals("hace 1 hora", UploadDates.localize("an hour ago", spanish))
        assertEquals("Transmitido hace 2 semanas", UploadDates.localize("Streamed 2 weeks ago", spanish))
    }

    @Test
    fun `lo que ya viene en espanol u otro texto no cambia`() {
        assertEquals("hace 17 años", UploadDates.localize("hace 17 años", spanish))
        assertEquals("Premiered Jan 5, 2020", UploadDates.localize("Premiered Jan 5, 2020", spanish))
        assertNull(UploadDates.localize(null, spanish))
    }

    @Test
    fun `con el telefono en otro idioma queda como vino`() {
        assertEquals("17 years ago", UploadDates.localize("17 years ago", Locale.ENGLISH))
    }
}
