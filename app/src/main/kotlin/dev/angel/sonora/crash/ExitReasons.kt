package dev.angel.sonora.crash

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import dev.angel.sonora.core.domain.repository.Diagnostics
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cómo se cerró la app las veces anteriores, según Android (11 o más): lo que el manejador de cierres no alcanza a
 * guardar, como un cierre del motor nativo o cuando Android la cierra por congelarse (ANR). Al abrirla se anota en el
 * registro de diagnóstico, se guarda en `Fallos/` y se ofrece para avisar a soporte, como un cierre normal.
 */
object ExitReasons {
    private const val PREFS = "salidas"
    private const val LAST_SEEN = "ultima"
    private const val MAX_EXITS = 10
    private const val MAX_TRACE_CHARS = 20_000

    fun collect(context: Context, diagnostics: Diagnostics) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            collectExits(context, diagnostics)
        } catch (
            // Es solo información extra: si Android no la da, no pasa nada.
            @Suppress("TooGenericExceptionCaught") _: RuntimeException,
        ) {
            Unit
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun collectExits(context: Context, diagnostics: Diagnostics) {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastSeen = prefs.getLong(LAST_SEEN, 0)
        val exits = manager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS)
            .filter { it.timestamp > lastSeen }
            .sortedBy { it.timestamp }
        exits.forEach { exit ->
            val at = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(exit.timestamp))
            val summary = "${name(exit.reason)} · ${exit.description.orEmpty()} · importancia ${exit.importance} · $at"
            diagnostics.event("salida", summary)
            if (exit.reason in SERIOUS) {
                val report = CrashReports.header(at) + summary + "\n\n" + trace(exit)
                CrashReports.storeExternal(context, report)
                CrashReports.offer(context, report)
            }
        }
        exits.maxOfOrNull { it.timestamp }?.let { prefs.edit { putLong(LAST_SEEN, it) } }
    }

    /** La traza que guarda Android de un congelamiento (texto); de los cierres nativos no hay texto legible. */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun trace(exit: ApplicationExitInfo): String {
        if (exit.reason != ApplicationExitInfo.REASON_ANR) return ""
        return try {
            exit.traceInputStream?.bufferedReader()?.use { it.readText() }.orEmpty().take(MAX_TRACE_CHARS)
        } catch (_: IOException) {
            ""
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun name(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_ANR -> "congelada (ANR)"
        ApplicationExitInfo.REASON_CRASH -> "cierre"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "cierre del motor nativo"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "sin memoria"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "uso excesivo"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "falló al iniciar"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "cerrada por el usuario"
        ApplicationExitInfo.REASON_EXIT_SELF -> "se cerró sola (normal)"
        ApplicationExitInfo.REASON_SIGNALED -> "terminada por el sistema"
        else -> "otra ($reason)"
    }

    /** Lo que vale la pena mandar a soporte (el cierre normal ya lo guarda [CrashReports] con su traza). */
    private val SERIOUS: Set<Int>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            setOf(
                ApplicationExitInfo.REASON_ANR,
                ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
            )
        } else {
            emptySet()
        }
}
