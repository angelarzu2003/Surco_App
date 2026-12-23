package dev.angel.sonora.core.data.problems

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.ErrorReason
import dev.angel.sonora.core.testing.FakeDiagnostics
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileProblemLogTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val folder = File(context.filesDir, "diagnostico")
    private var clock = 1_000L

    /** Sin cambiar de hilo: lo anotado ya está en el archivo cuando `record` regresa. */
    private fun log(): FileProblemLog {
        val log = FileProblemLog(context, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, FakeDiagnostics())
        log.now = { clock }
        return log
    }

    @Before
    fun clean() {
        folder.deleteRecursively()
    }

    @Test
    fun `nothing recorded means empty lists`() = runTest {
        assertTrue(log().recent().isEmpty())
        assertTrue(log().counts().isEmpty())
    }

    @Test
    fun `a failure keeps its code, when and the error in one line`() = runTest {
        val log = log()
        log.record(ErrorCode.DATA_AUTO_BACKUP, IOException("No se pudo crear\tsonora-respaldo.json\nen la carpeta"), "a mano")

        val entry = log.recent().single()
        assertEquals(1_000L, entry.atMs)
        assertEquals("DAT-03·R13", entry.code)
        assertEquals("a mano · IOException: No se pudo crear sonora-respaldo.json en la carpeta", entry.detail)
    }

    @Test
    fun `nothing personal is kept from the message`() = runTest {
        val log = log()
        log.record(ErrorCode.LIBRARY_TAGS, IOException("/storage/emulated/0/Music/Mi canción.mp3: open failed: EACCES"))
        assertEquals("IOException: <ruta>: open failed: EACCES", log.recent().single().detail)
    }

    @Test
    fun `the newest comes first and it survives closing the app`() = runTest {
        log().record(ErrorCode.DATA_SAVE, IOException("sin permiso"))
        clock = 2_000L
        log().record(ErrorCode.DATA_READ, IllegalStateException())

        val entries = log().recent()
        assertEquals(listOf(ErrorCode.DATA_READ, ErrorCode.DATA_SAVE), entries.map { it.what })
        assertEquals("un error sin mensaje deja solo su clase", "IllegalStateException", entries.first().detail)
    }

    /** Sin internet, lo mismo falla cientos de veces: una anotación por minuto, pero se cuentan todas. */
    @Test
    fun `what repeats at once is written once and counted every time`() = runTest {
        val log = log()
        repeat(100) {
            clock += 10
            log.record(ErrorCode.LYRICS_SEARCH, UnknownHostException())
        }
        assertEquals(1, log.recent().size)
        assertEquals(100, log.counts().single().times)

        clock += 60_000
        log.record(ErrorCode.LYRICS_SEARCH, UnknownHostException())
        assertEquals(2, log.recent().size)
        val count = log().counts().single()
        assertEquals(101, count.times)
        assertEquals("la primera vez no cambia", 1_010L, count.firstMs)
        assertEquals(clock, count.lastMs)
    }

    @Test
    fun `counts put the serious first and then what repeats most`() = runTest {
        val log = log()
        log.record(ErrorCode.DATA_SAVE, IOException())
        repeat(3) { log.record(ErrorCode.LYRICS_SEARCH, SocketTimeoutException()) }
        repeat(5) { log.record(ErrorCode.LYRICS_SEARCH, UnknownHostException()) }

        assertEquals(listOf("DAT-01·R13", "LET-01·R01", "LET-01·R02"), log.counts().map { it.code })
        assertEquals(listOf(1, 5, 3), log.counts().map { it.times })
    }

    @Test
    fun `clearing the log starts counting again`() = runTest {
        val log = log()
        log.record(ErrorCode.DATA_SAVE, IOException())
        folder.deleteRecursively()
        clock += 120_000
        log.record(ErrorCode.DATA_SAVE, IOException())
        assertEquals(1, log.counts().single().times)
    }

    @Test
    fun `lines from before the codes or damaged ones are skipped`() = runTest {
        folder.mkdirs()
        File(folder, "problemas.txt").writeText("1000\tguardar-datos\tIOException: x\nbasura\n5\tXXX-01\tR01\tnada\n7\tDAT-01\tR13\tbien\n")
        File(folder, "conteo.txt").writeText("DAT-01\tR13\tno\t1\t2\t3.0.0\nDAT-01\tR11\t4\t1\t2\t3.0.0\n")

        assertEquals(listOf("bien"), log().recent().map { it.detail })
        val count = log().counts().single()
        assertEquals(ErrorReason.NO_SPACE to 4, count.reason to count.times)
    }

    @Test
    fun `only the most recent failures are kept and long messages are cut`() = runTest {
        val log = log()
        repeat(65) { index ->
            clock = index * 60_000L
            log.record(ErrorCode.DATA_SAVE, IOException("x".repeat(500)))
        }

        val entries = log.recent()
        assertEquals(60, entries.size)
        assertEquals("se quedan los últimos", 64 * 60_000L, entries.first().atMs)
        assertEquals(220, entries.first().detail.length)
        assertFalse(entries.any { it.atMs == 0L })
    }
}
