package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.engine.recommender.ia.IaIntegrity.Status
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IaIntegrityTest {
    @get:Rule val temp = TemporaryFolder()

    /** Las preferencias privadas de la app. */
    private val store = object : IaIntegrity.Store {
        val values = mutableMapOf<String, String>()

        override fun get(key: String) = values[key]

        override fun set(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }

    /** Como el ctime del sistema: cada escritura lo cambia y quien escribe no puede elegirlo. */
    private val ctime = mutableMapOf<String, Int>()
    private val integrity = IaIntegrity(store) { file -> if (file.isFile) "${file.length()}:${ctime[file.name] ?: 0}" else null }

    private val required = listOf("mapa.bin", "manifiesto.json")

    private fun write(dir: File, name: String, text: String) {
        File(dir, name).writeText(text)
        ctime[name] = (ctime[name] ?: 0) + 1
    }

    /** Una carpeta como la de un modelo bajado, con las sumas que llegaron de GitHub. */
    private fun downloaded(): File {
        val dir = temp.newFolder("completo")
        write(dir, "mapa.bin", "vectores")
        write(dir, "manifiesto.json", "{}")
        val sums = required.associateWith { IaIntegrity.sha256(File(dir, it).readBytes()) }
        integrity.trust(dir, sums, integrity.verify(dir, sums))
        return dir
    }

    @Test
    fun `a downloaded model is trusted without reading it again`() {
        val dir = downloaded()
        assertEquals(Status.TRUSTED, integrity.quickCheck(dir, required))
    }

    @Test
    fun `a model nobody downloaded through the app is not used`() {
        val dir = temp.newFolder("a-mano")
        write(dir, "mapa.bin", "vectores")
        write(dir, "manifiesto.json", "{}")
        assertEquals(Status.UNKNOWN, integrity.quickCheck(dir, required))
        assertEquals(Status.UNKNOWN, integrity.fullCheck(dir))
    }

    @Test
    fun `a file changed by another app is noticed and never trusted`() {
        val dir = downloaded()
        write(dir, "mapa.bin", "vectorez")
        assertEquals(Status.NEEDS_CHECK, integrity.quickCheck(dir, required))
        assertEquals(Status.TAMPERED, integrity.fullCheck(dir))
        // Se recuerda: no se vuelve a leer todo en cada apertura mientras siga igual.
        assertEquals(Status.TAMPERED, integrity.quickCheck(dir, required))
    }

    @Test
    fun `changing the manifest together with the files does not help`() {
        val dir = downloaded()
        // Lo que podía hacer otra app antes: cambiar un archivo y poner su suma nueva en el manifiesto de la carpeta.
        write(dir, "mapa.bin", "otro mapa")
        write(dir, "manifiesto.json", """{"archivos":{"mapa.bin":{"sha256":"${IaIntegrity.sha256("otro mapa".toByteArray())}"}}}""")
        assertEquals(Status.TAMPERED, integrity.fullCheck(dir))
    }

    @Test
    fun `a file that was only touched is checked once and trusted again`() {
        val dir = downloaded()
        write(dir, "mapa.bin", "vectores")
        assertEquals(Status.NEEDS_CHECK, integrity.quickCheck(dir, required))
        assertEquals(Status.TRUSTED, integrity.fullCheck(dir))
        assertEquals(Status.TRUSTED, integrity.quickCheck(dir, required))
    }

    @Test
    fun `a deleted file makes the model unusable`() {
        val dir = downloaded()
        File(dir, "mapa.bin").delete()
        assertEquals(Status.TAMPERED, integrity.fullCheck(dir))
    }

    @Test
    fun `files the sums do not cover are reported as unknown`() {
        val dir = downloaded()
        assertEquals(Status.UNKNOWN, integrity.quickCheck(dir, required + "canciones.db"))
        assertTrue(integrity.covers(dir, "mapa.bin"))
        assertFalse(integrity.covers(dir, "prueba.json"))
    }

    @Test
    fun `verify only returns the files whose content matches`() {
        val dir = temp.newFolder("parcial")
        write(dir, "mapa.bin", "vectores")
        write(dir, "manifiesto.json", "{}")
        val sums = mapOf(
            "mapa.bin" to IaIntegrity.sha256("otra cosa".toByteArray()),
            "manifiesto.json" to IaIntegrity.sha256("{}".toByteArray()),
        )
        assertEquals(setOf("manifiesto.json"), integrity.verify(dir, sums).keys)
    }

    @Test
    fun `a new download forgets that the previous one was tampered`() {
        val dir = downloaded()
        write(dir, "mapa.bin", "vectorez")
        assertEquals(Status.TAMPERED, integrity.fullCheck(dir))
        val sums = required.associateWith { IaIntegrity.sha256(File(dir, it).readBytes()) }
        integrity.trust(dir, sums)
        assertEquals(Status.NEEDS_CHECK, integrity.quickCheck(dir, required))
        assertEquals(Status.TRUSTED, integrity.fullCheck(dir))
    }
}
