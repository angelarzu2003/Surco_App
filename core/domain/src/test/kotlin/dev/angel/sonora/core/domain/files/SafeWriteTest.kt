package dev.angel.sonora.core.domain.files

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SafeWriteTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `it creates the folder, replaces what was there and leaves nothing behind`() {
        val file = File(folder.root, "datos/lista.json")
        file.writeSafely("uno")
        file.writeSafely("dos")
        assertEquals("dos", file.readText())
        assertEquals(listOf("lista.json"), file.parentFile!!.list()!!.toList())
    }

    @Test
    fun `when it cannot write, what was saved stays`() {
        val file = File(folder.root, "lista.json").apply { writeText("lo de antes") }
        // Una carpeta con el nombre del archivo temporal: no se puede escribir ahí (como sin espacio).
        File(folder.root, "lista.json.tmp/x").apply { parentFile!!.mkdirs() }.writeText("x")
        assertThrows(IOException::class.java) { file.writeSafely("lo nuevo") }
        assertEquals("lo de antes", file.readText())
    }
}
