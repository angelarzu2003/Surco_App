package dev.angel.sonora.core.data.problems

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.testing.FakeDiagnostics
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileProblemLogTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var clock = 1_000L

    /** Sin cambiar de hilo: lo anotado ya está en el archivo cuando `record` regresa. */
    private fun log(): FileProblemLog {
        val log = FileProblemLog(context, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, FakeDiagnostics())
        log.now = { clock }
        return log
    }

    @Before
    fun clean() {
        File(context.filesDir, "diagnostico").deleteRecursively()
    }

    @Test
    fun `nothing recorded means an empty list`() = runTest {
        assertTrue(log().recent().isEmpty())
    }

    @Test
    fun `a failure keeps where it happened, when and the error in one line`() = runTest {
        val log = log()
        log.record("copia-automatica", IOException("No se pudo crear\tsonora-respaldo.json\nen la carpeta"))

        val entry = log.recent().single()
        assertEquals(1_000L, entry.atMs)
        assertEquals("copia-automatica", entry.where)
        assertEquals("IOException: No se pudo crear sonora-respaldo.json en la carpeta", entry.error)
    }

    @Test
    fun `the newest comes first and it survives closing the app`() = runTest {
        log().record("guardar-datos", IOException("sin espacio"))
        clock = 2_000L
        log().record("leer-datos", IllegalStateException())

        val entries = log().recent()
        assertEquals(listOf("leer-datos", "guardar-datos"), entries.map { it.where })
        assertEquals("un error sin mensaje deja solo su clase", "IllegalStateException", entries.first().error)
    }

    @Test
    fun `only the most recent failures are kept and long messages are cut`() = runTest {
        val log = log()
        repeat(35) { index ->
            clock = index.toLong()
            log.record("guardar-datos", IOException("x".repeat(500)))
        }

        val entries = log.recent()
        assertEquals(30, entries.size)
        assertEquals("se quedan los últimos", 34L, entries.first().atMs)
        assertEquals(5L, entries.last().atMs)
        assertEquals("IOException: ".length + 200, entries.first().error.length)
    }
}
