package dev.angel.sonora.crash

import android.content.Context
import android.content.Intent
import android.os.Build
import dev.angel.sonora.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cierres inesperados, sin servicios de terceros: si la app se cae, se guarda el error en el teléfono y, al volver a
 * abrirla, se ofrece compartirlo (por WhatsApp, correo…) con quien la mantiene. No se envía nada solo.
 * Solo errores de Kotlin/Java: si se cae el motor nativo, Android no da oportunidad de guardarlo.
 */
object CrashReports {
    private const val FILE = "crash/last.txt"
    private const val MAX_STACK_CHARS = 12_000

    fun install(context: Context) {
        val file = File(context.filesDir, FILE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { save(file, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** El reporte del último cierre, si hubo uno que todavía no se compartió ni se descartó. */
    fun pending(context: Context): String? = File(context.filesDir, FILE).takeIf { it.isFile }?.readText()

    fun discard(context: Context) {
        File(context.filesDir, FILE).delete()
    }

    fun shareIntent(report: String): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Sonora ${BuildConfig.VERSION_NAME}: cierre inesperado")
            .putExtra(Intent.EXTRA_TEXT, report),
        null,
    )

    /** Versión, teléfono y error: lo necesario para encontrar el fallo, sin canciones, listas ni nada personal. */
    internal fun format(thread: String, error: Throwable, at: Date = Date()): String {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString().take(MAX_STACK_CHARS)
        return buildString {
            appendLine("Sonora ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(at) + " · hilo $thread")
            appendLine()
            append(trace)
        }
    }

    private fun save(file: File, thread: Thread, error: Throwable) {
        file.parentFile?.mkdirs()
        file.writeText(format(thread.name, error))
    }
}
