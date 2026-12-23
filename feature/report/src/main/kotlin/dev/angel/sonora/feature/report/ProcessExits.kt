package dev.angel.sonora.feature.report

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import dev.angel.sonora.core.domain.diagnostics.ErrorCode

/**
 * Por qué Android cerró la app las últimas veces (Android 11 o más), en palabras: el motivo, qué tan a la vista estaba
 * (en pantalla, sonando en segundo plano, guardada en memoria) y en qué iba la música en ese momento (lo deja anotado
 * el reproductor con `setProcessStateSummary`). Lo usan el reporte y el registro de diagnóstico al abrir la app.
 * Pedido del dueño (20/12): "haz lo de por qué se cerró", para las pausas y cierres que nadie ve.
 */
object ProcessExits {

    /** Un cierre, ya en palabras. */
    data class Exit(
        val atMs: Long,
        /** El motivo tal cual lo da Android (ApplicationExitInfo.REASON_*). */
        val code: Int,
        val reason: String,
        val detail: String?,
        val importance: String,
        /** Lo que dejó anotado el reproductor ("sonando", "en pausa"…); null si no había nada. */
        val music: String?,
        val memoryMb: Long,
        /** "principal" o el proceso aparte (":video"). */
        val process: String,
        /** Vale la pena mandarlo a soporte con su traza (congelada, cierre nativo, falló al iniciar). */
        val serious: Boolean,
    )

    /** Los últimos [max] cierres, del más nuevo al más viejo; vacío antes de Android 11 o si Android no los da. */
    fun recent(context: Context, max: Int = MAX_EXITS): List<Exit> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return runCatching { read(context, max) }.getOrDefault(emptyList())
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun read(context: Context, max: Int): List<Exit> {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        return manager.getHistoricalProcessExitReasons(context.packageName, 0, max).map { describe(context, it) }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun describe(context: Context, exit: ApplicationExitInfo): Exit {
        val signal = if (exit.reason == ApplicationExitInfo.REASON_SIGNALED) " · señal ${exit.status}" else ""
        return Exit(
            atMs = exit.timestamp,
            code = exit.reason,
            reason = reason(exit.reason) + signal,
            detail = exit.description?.take(MAX_DETAIL),
            importance = importance(exit.importance),
            music = exit.processStateSummary?.decodeToString()?.takeIf { it.isNotBlank() },
            memoryMb = exit.pss / KB_PER_MB,
            process = exit.processName.removePrefix(context.packageName).ifEmpty { "principal" },
            serious = exit.reason in SERIOUS,
        )
    }

    /**
     * El cierre más nuevo, después de [sinceMs], en que Android (o el limpiador del teléfono) cerró la app con la música
     * sonando: lo que el usuario vive como "se paró sola". No cuenta los cierres por error (ya tienen su aviso), las
     * actualizaciones ni cuando la app se cerró sola.
     */
    fun cutWhilePlaying(exits: List<Exit>, sinceMs: Long): Exit? = exits
        .filter { it.atMs > sinceMs && it.code in CUT_REASONS && it.process == "principal" }
        .filter { exit -> exit.music?.let { it.startsWith("sonando") || it.startsWith("esperando") } == true }
        .maxByOrNull { it.atMs }

    /** Con su código, los cierres se cuentan igual que los demás fallos; null si fue algo normal (salir, actualizar). */
    fun errorCode(exit: Exit): ErrorCode? = when {
        exit.code == CRASH || exit.code == FAILED_TO_START -> ErrorCode.APP_CRASH
        exit.code == NATIVE_CRASH -> ErrorCode.APP_NATIVE_CRASH
        exit.code == NOT_RESPONDING -> ErrorCode.APP_FROZEN
        cutWhilePlaying(listOf(exit), sinceMs = 0) != null -> ErrorCode.APP_CUT_WHILE_PLAYING
        exit.code == LOW_MEMORY -> ErrorCode.APP_KILLED_BY_MEMORY
        else -> null
    }

    /** "Motivo · detalle · importancia · música" en una línea, para el registro. */
    fun line(exit: Exit): String = listOfNotNull(
        exit.reason,
        exit.detail,
        exit.importance,
        exit.music?.let { "música: $it" },
        "${exit.memoryMb} MB",
        exit.process.takeIf { it != "principal" },
    ).joinToString(" · ")

    private fun reason(reason: Int): String = REASONS[reason] ?: "desconocido ($reason)"

    /** Qué tan a la vista estaba: "sonando en segundo plano" es el servicio de música; "guardada" ya no hacía nada. */
    @Suppress("DEPRECATION")
    private fun importance(value: Int): String = when {
        value <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "en pantalla"
        value <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "sonando en segundo plano"
        value <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "visible"
        value <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "perceptible"
        value <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE -> "servicio en segundo plano"
        value <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CANT_SAVE_STATE -> "en segundo plano"
        value <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED -> "guardada en memoria"
        else -> "ya no estaba ($value)"
    }

    /** Lo que se guarda en `Fallos/` y se ofrece para avisar a soporte (el cierre normal ya lo guarda su manejador). */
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

    /**
     * Cierres que vienen de afuera: el sistema (señal, sin memoria, uso excesivo, congelada), el limpiador o el botón de
     * limpiar recientes del fabricante (detenida a la fuerza, cerrada por el usuario) y "otro motivo".
     */
    private val CUT_REASONS = setOf(2, 3, 9, 10, 11, 12, 13, 14)

    /** Los motivos de ApplicationExitInfo (REASON_*) en palabras; los números son los mismos en todos los Android. */
    private val REASONS = mapOf(
        1 to "se cerró sola (normal)",
        2 to "terminada por el sistema",
        3 to "sin memoria",
        4 to "cierre",
        5 to "cierre del motor nativo",
        6 to "congelada (ANR)",
        7 to "falló al iniciar",
        8 to "cambió un permiso",
        9 to "uso excesivo",
        10 to "cerrada por el usuario",
        11 to "detenida a la fuerza (Ajustes o limpiador)",
        12 to "murió algo de lo que dependía",
        13 to "otro motivo del sistema (a veces el del fabricante)",
        14 to "congelada por Android en segundo plano",
        15 to "la app se desactivó o cambió",
        16 to "se actualizó la app",
    )

    private const val LOW_MEMORY = 3
    private const val CRASH = 4
    private const val NATIVE_CRASH = 5
    private const val NOT_RESPONDING = 6
    private const val FAILED_TO_START = 7
    private const val MAX_EXITS = 10
    private const val MAX_DETAIL = 160
    private const val KB_PER_MB = 1_024L
}
