package dev.angel.sonora.update

import dev.angel.sonora.BuildConfig
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class VersionChangesTest {

    @Test
    fun `each section goes to its place and the short part before the colon is the title`() {
        val changes = VersionChanges.of(
            """
            Surco 3.0.0

            Implementaciones nuevas
            • «Tu año en Surco»: tus artistas, con una imagen para compartir.
            • Si tu teléfono cierra Surco, te dice cómo evitarlo.

            Mejoras
            • La app abre más rápido.

            Errores solucionados
            • Un cierre al descargar.

            ¿Encontraste un fallo?
            • Ve a Ajustes → Reportar un problema.

            <!-- solo-pagina -->
            **Descargar:** [Surco](https://github.com/x)
            """.trimIndent(),
        )

        val year = Change("Tu año en Surco", "Tus artistas, con una imagen para compartir.")
        assertEquals(listOf(year, Change(null, "Si tu teléfono cierra Surco, te dice cómo evitarlo.")), changes.news)
        assertEquals(listOf("La app abre más rápido."), changes.improvements)
        assertEquals(listOf("Un cierre al descargar."), changes.fixes)
        assertEquals(listOf(ExtraChanges("¿Encontraste un fallo?", listOf("Ve a Ajustes → Reportar un problema."))), changes.extras)
    }

    @Test
    fun `several skipped versions are joined without repeating`() {
        val fault = "¿Encontraste un fallo?\n• Ve a Ajustes."
        val changes = VersionChanges.of(
            "Surco 2.0.2\n\nMejoras\n• Más rápida.\n\n$fault\n\nSurco 2.0.1\n\n- Una lista vieja, sin apartados.\n\nMejoras\n• Otra.\n\n$fault",
        )

        assertEquals(listOf(Change(null, "Una lista vieja, sin apartados.")), changes.news)
        assertEquals(listOf("Más rápida.", "Otra."), changes.improvements)
        assertEquals(1, changes.extras.size)
    }

    @Test
    fun `a sentence with a colon is not a title`() {
        val line = "Las descargas que borrabas y volvían a bajarse solas: ya no regresan."

        assertEquals(listOf(Change(null, line)), VersionChanges.of("• $line").news)
    }

    /** Las que se van a publicar: con otro apartado o un título largo, el mosaico no las enseñaría como se espera. */
    @Test
    fun `the notes of this version fill the mosaic`() {
        val notes = File("../docs/publicaciones/notas-${BuildConfig.VERSION_NAME.substringBefore('-')}.md")
        assumeTrue(notes.isFile)
        val changes = VersionChanges.of(notes.readText())

        changes.news.forEach { assertNotNull("Sin título corto: ${it.text}", it.title) }
        assertTrue(changes.improvements.isNotEmpty() || changes.fixes.isNotEmpty() || changes.news.isNotEmpty())
        assertEquals(listOf("¿Encontraste un fallo?"), changes.extras.map { it.title })
    }
}
