package dev.angel.sonora.crash

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.data.problems.FileDiagnostics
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
        Thread.setDefaultUncaughtExceptionHandler(handler(context, Thread.getDefaultUncaughtExceptionHandler()))
    }

    /** Guarda el cierre y luego deja actuar a [previous] (el de Android, que cierra la app). */
    internal fun handler(context: Context, previous: Thread.UncaughtExceptionHandler?): Thread.UncaughtExceptionHandler {
        ContextHolder.context = context.applicationContext
        val file = File(context.filesDir, FILE)
        return Thread.UncaughtExceptionHandler { thread, error ->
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
        val report = format(thread.name, error)
        file.parentFile?.mkdirs()
        file.writeText(report)
        // También al registro de diagnóstico y a la carpeta del teléfono: si la app no vuelve a abrir, igual se puede sacar.
        ContextHolder.context?.let { context ->
            runCatching { FileDiagnostics.appendNow(context, "cierre", report) }
            runCatching { storeExternal(context, report) }
        }
    }

    /** Versión, teléfono y hora (para los cierres que Android cuenta después, ver [ExitReasons]). */
    internal fun header(at: String): String = buildString {
        appendLine("Surco ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine(at)
        appendLine()
    }

    /** Lo ofrece para avisar a soporte al abrir, si no hay ya otro cierre pendiente. */
    fun offer(context: Context, report: String) {
        val file = File(context.filesDir, FILE)
        if (file.isFile) return
        file.parentFile?.mkdirs()
        file.writeText(report)
    }

    /**
     * Una copia en `Surco/Fallos/` (o `Surco Exp/Fallos/`) del almacenamiento: se puede sacar con el administrador de
     * archivos o conectando el teléfono a la PC aunque la app no llegue a abrir. Solo con el permiso de "todos los
     * archivos" (el mismo de la carpeta de datos); se guardan los últimos [MAX_EXTERNAL].
     */
    fun storeExternal(context: Context, report: String) {
        if (!canWriteStorage(context)) return
        val app = if (context.packageName.endsWith(".experimental")) "Surco Exp" else "Surco"
        val folder = File(Environment.getExternalStorageDirectory(), "$app/Fallos").apply { mkdirs() }
        val name = "fallo-" + SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date()) + ".txt"
        File(folder, name).writeText(report)
        folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MAX_EXTERNAL)?.forEach { it.delete() }
    }

    private fun canWriteStorage(context: Context): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    private const val MAX_EXTERNAL = 10

    /**
     * El contexto de la app para el manejador de cierres (se guarda en [install]). Es el de la aplicación, que vive lo
     * mismo que el proceso: no retiene ninguna pantalla (el aviso de Lint no distingue).
     */
    @SuppressLint("StaticFieldLeak")
    private object ContextHolder {
        @Volatile var context: Context? = null
    }
}
