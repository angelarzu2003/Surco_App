package dev.angel.sonora.crash

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Date
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CrashReportsTest {

    @Test
    fun `the report says version, phone and error, nothing else`() {
        val report = CrashReports.format("main", IllegalStateException("se rompió algo"), Date(0))
        assertTrue(report.startsWith("Sonora "))
        assertTrue(report.contains("Android "))
        assertTrue(report.contains("hilo main"))
        assertTrue(report.contains("IllegalStateException: se rompió algo"))
    }

    @Test
    fun `a crash is kept until it is shared or discarded`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val original = Thread.getDefaultUncaughtExceptionHandler()
        try {
            assertNull(CrashReports.pending(context))
            // Sin el manejador del entorno de pruebas detrás (algunos interceptan el error antes y el reporte no se
            // guardaba según cómo corrieran las pruebas): se llama directo al que instala la app.
            Thread.setDefaultUncaughtExceptionHandler { _, _ -> }
            CrashReports.install(context)
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(
                Thread.currentThread(),
                IllegalStateException("prueba de cierre"),
            )
            assertTrue(CrashReports.pending(context).orEmpty().contains("prueba de cierre"))
            CrashReports.discard(context)
            assertNull(CrashReports.pending(context))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(original)
        }
    }
}
