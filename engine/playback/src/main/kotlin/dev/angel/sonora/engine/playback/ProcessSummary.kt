package dev.angel.sonora.engine.playback

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Le dice a Android en qué va la música ("sonando · youtube", "en pausa"): si Android cierra la app, lo guarda junto al
 * motivo del cierre y el reporte dice "terminada por el sistema · sonando en segundo plano · música: sonando". Así se
 * distingue un cierre mientras sonaba (el que el usuario nota como "se paró sola") de uno con la música ya en pausa.
 */
internal object ProcessSummary {
    /** Android guarda hasta 128 bytes. */
    private const val MAX_BYTES = 128

    fun set(context: Context, text: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val all = text.encodeToByteArray()
            val bytes = all.copyOf(minOf(all.size, MAX_BYTES))
            context.getSystemService(ActivityManager::class.java)?.setProcessStateSummary(bytes)
        }
    }
}
