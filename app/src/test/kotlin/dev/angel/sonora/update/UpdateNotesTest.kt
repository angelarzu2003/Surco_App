package dev.angel.sonora.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UpdateNotesTest {

    @Test
    fun `only the improvements are shown, without links or steps`() {
        val notes = """
            Sonora 1.8.4

            - **Actualizar con un toque:** se instala sola.
            - Biblioteca abre en Canciones.

            <!-- solo-pagina -->
            **Descargar:** [Sonora-1.8.4.apk](https://github.com/angelarzu2003/sonora-releases/releases/download/v1.8.4-instalar/Sonora-1.8.4.apk)

            Si todavía tienes la 1.7.1, primero guarda tu respaldo.
        """.trimIndent()
        assertEquals(
            "Sonora 1.8.4\n\n• Actualizar con un toque: se instala sola.\n• Biblioteca abre en Canciones.",
            UpdateNotes.forDialog(notes),
        )
    }

    @Test
    fun `notes from before the marker still lose their link and install steps`() {
        val notes = """
            Sonora 1.8.3

            - Actualizar con internet lento.

            Si tienes la 1.8.1 o la 1.8.2, esta vez Actualizar abre esta página.

            **Descargar:** [Sonora-1.8.3.apk](https://github.com/angelarzu2003/sonora-releases/releases/download/v1.8.3-instalar/Sonora-1.8.3.apk)

            Si todavía tienes la 1.7.1, primero guarda tu respaldo.
        """.trimIndent()
        val shown = UpdateNotes.forDialog(notes)
        assertEquals("Sonora 1.8.3\n\n• Actualizar con internet lento.", shown)
        assertFalse(shown.contains("github"))
    }
}
