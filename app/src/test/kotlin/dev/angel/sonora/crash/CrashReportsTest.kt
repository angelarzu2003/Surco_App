package dev.angel.sonora.crash

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.Date
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Con una aplicación vacía: con la de Surco, lo que arranca en su onCreate (la copia automática de la carpeta de datos)
 * se caía en segundo plano en el Android de Robolectric, el manejador de cierres que instala guardaba ese error encima
 * del de la prueba, y la prueba fallaba según cuánto tardara ese hilo.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class CrashReportsTest {

    @Test
    fun `the report says version, phone and error, nothing else`() {
        val report = CrashReports.format("main", IllegalStateException("se rompió algo"), Date(0))
        assertTrue(report.startsWith("Surco "))
        assertTrue(report.contains("Android "))
        assertTrue(report.contains("hilo main"))
        assertTrue(report.contains("IllegalStateException: se rompió algo"))
    }

    @Test
    fun `urls with signatures, content uris and storage paths are hidden but stack lines are kept`() {
        val url = "https://rr1.googlevideo.com/videoplayback?expire=1&sig=SECRETO&pot=TOKEN&itag=251"
        val error = java.io.IOException("HTTP 403 en $url (content://media/external/audio/7 · /storage/emulated/0/Música/mía.mp3)")
        val report = CrashReports.format("main", error, Date(0))
        assertTrue(report.contains("https://rr1.googlevideo.com/…"))
        assertFalse(report.contains("sig="))
        assertFalse(report.contains("pot="))
        assertTrue(report.contains("content://<oculto>"))
        assertFalse(report.contains("mía.mp3"))
        assertTrue(report.contains("<ruta>"))
        // Las líneas de la pila quedan intactas.
        assertTrue(report.lines().any { it.trim().startsWith("at dev.angel.sonora.crash.CrashReportsTest.") && it.contains(".kt:") })
    }

    @Test
    fun `a crash is kept until it is shared or discarded`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Sin pasar por el manejador global de Java: corriendo junto a otras pruebas, otro código podía cambiarlo
        // entre instalarlo y usarlo, y el reporte no se guardaba (fallaba en grupo y pasaba sola).
        CrashReports.discard(context)
        var passedOn = false
        CrashReports.handler(context, previous = { _, _ -> passedOn = true })
            .uncaughtException(Thread.currentThread(), IllegalStateException("prueba de cierre"))
        assertTrue(CrashReports.pending(context).orEmpty().contains("prueba de cierre"))
        assertTrue(passedOn)
        CrashReports.discard(context)
        assertNull(CrashReports.pending(context))
    }

    @Test
    fun `without room for the report the app still opens`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Donde va la carpeta hay un archivo: escribir falla igual que con el teléfono lleno.
        val folder = File(context.filesDir, "crash").apply {
            deleteRecursively()
            writeText("")
        }
        try {
            CrashReports.offer(context, "cierre anterior")
            assertNull(CrashReports.pending(context))
        } finally {
            folder.delete()
        }
    }
}
