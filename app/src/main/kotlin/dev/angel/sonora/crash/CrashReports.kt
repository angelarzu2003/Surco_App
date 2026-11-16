package dev.angel.sonora.crash

import android.content.Context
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
 * abrirla, se ofrece mandarlo a soporte con "Reportar un problema" (por correo, con lo que se cuente). No se envía nada
 * solo.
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

    /** Versión, teléfono y error: lo necesario para encontrar el fallo, sin canciones, listas ni nada personal. */
    internal fun format(thread: String, error: Throwable, at: Date = Date()): String {
        val trace = redact(StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()).take(MAX_STACK_CHARS)
        return buildString {
            appendLine("Surco ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(at) + " · hilo $thread")
            appendLine()
            append(trace)
        }
    }

    /**
     * El mensaje de un error de red puede traer la URL del audio con sus firmas (`sig=`, `pot=`), y uno de archivos la
     * ruta con nombres de carpetas del usuario; el reporte se manda por correo. De cada URL queda el esquema y el host,
     * y se ocultan las direcciones `content://` y las rutas del almacenamiento. Las líneas `at paquete.Clase(...)` no se
     * tocan: son lo que sirve para encontrar el fallo.
     */
    internal fun redact(text: String): String = text.lines().joinToString("\n") { line ->
        if (STACK_FRAME.matches(line)) {
            line
        } else {
            line.replace(CONTENT_URI, "content://<oculto>")
                .replace(URL) { "${it.groupValues[1]}://${it.groupValues[2]}/…" }
                .replace(STORAGE_PATH, "<ruta>")
        }
    }

    private val STACK_FRAME = Regex("""^\s*at [\w$.<>]+\(.*\)\s*$""")
    private val CONTENT_URI = Regex("""content://\S+""")
    private val URL = Regex("""\b(https?)://([^/\s?#:]+(?::\d+)?)\S*""")
    private val STORAGE_PATH = Regex("""/(?:storage|sdcard)/\S+""")

    private fun save(file: File, thread: Thread, error: Throwable) {
        file.parentFile?.mkdirs()
        file.writeText(format(thread.name, error))
    }
}
