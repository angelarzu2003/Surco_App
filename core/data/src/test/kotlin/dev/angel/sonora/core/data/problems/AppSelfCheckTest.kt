package dev.angel.sonora.core.data.problems

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.data.online.RoomDownloadStore
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.testing.FakeProblemLog
import dev.angel.sonora.core.testing.FakeUserDataFolder
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppSelfCheckTest : DatabaseTest() {

    private val problems = FakeProblemLog()
    private val folder: File = Files.createTempDirectory("descargas").toFile()
    private var clock = 1_000_000_000L

    private fun check(free: Long = 5_000_000_000) = AppSelfCheck(
        ApplicationProvider.getApplicationContext<Context>(),
        db,
        RoomDownloadStore(db.streamingDao(), Dispatchers.IO),
        FakeUserDataFolder(),
        problems,
        Dispatchers.IO,
    ).apply {
        now = { clock }
        freeBytes = { free }
    }

    private fun recorded(code: ErrorCode) = problems.recorded.filter { it.what == code }.map { it.detail }

    @Test
    fun `a healthy app is told as fine and nothing about it is recorded`() = runTest {
        val lines = check().run()

        assertTrue("$lines", "Base de datos: bien" in lines)
        assertTrue("$lines", "Espacio libre: 5.0 GB" in lines)
        assertTrue("$lines", "Descargas: 0 listas, 0 fallidas, 0 sin su archivo, 0 en espera" in lines)
        assertFalse(problems.recorded.any { it.what != ErrorCode.PHONE_BATTERY_LIMIT })
        assertEquals("queda guardado para el reporte", lines, check().last())
    }

    /** En la pantalla dice "descargada" y sin internet no suena: eso es lo que nadie ve hasta que hace falta. */
    @Test
    fun `finished downloads without their file and failed ones are found`() = runTest {
        val store = RoomDownloadStore(db.streamingDao(), Dispatchers.IO)
        val tracks = seed(entity("1"), entity("2"), entity("3"), entity("4"))
        fun file(path: File) = DownloadedFile(path.path, "audio/mp4", 10, 128, 44_100, null)
        val present = File(folder, "a.m4a").apply { writeText("x") }
        store.markQueued(tracks.map { it.id })
        store.markDone(tracks[0].id, file(present))
        store.markDone(tracks[1].id, file(File(folder, "borrada.m4a")))
        store.markDone(tracks[2].id, file(File("/storage/SD-FUERA/Music/c.m4a")))
        store.markFailed(tracks[3].id, "HTTP 403")

        val lines = check().run()

        assertTrue("$lines", "Descargas: 3 listas, 1 fallidas, 1 sin su archivo, 0 en espera" in lines)
        assertEquals("la memoria SD que no está no cuenta", listOf("1 de 3"), recorded(ErrorCode.DOWNLOAD_FILE_MISSING))
        assertEquals(listOf("1: HTTP 403 (1)"), recorded(ErrorCode.DOWNLOAD_FAILED))
    }

    @Test
    fun `little space is noticed`() = runTest {
        check(free = 200_000_000).run()
        assertEquals(listOf("0.2 GB"), recorded(ErrorCode.PHONE_LOW_SPACE))
    }

    @Test
    fun `it runs once a day`() = runTest {
        val check = check()
        check.runIfDue()
        val first = check.last().first()
        clock += 3_600_000
        check.runIfDue()
        assertEquals("una hora después no se repite", first, check.last().first())
        clock += 24 * 3_600_000
        check.runIfDue()
        assertFalse(first == check.last().first())
    }
}
