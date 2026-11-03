package dev.angel.sonora.core.ui.performance

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Modo Eco activo (ver [dev.angel.sonora.core.domain.model.PerformanceMode]): sin vidrio ni desenfoques en tiempo real,
 * sin transiciones entre pantallas y sin colores calculados de la portada. Lo demás de la app queda igual.
 */
val LocalEcoMode = staticCompositionLocalOf { false }

/** Hasta aquí de memoria (un teléfono de 4 GB reporta unos 3.7 GB) el modo automático usa Modo Eco. */
private const val LOW_END_TOTAL_MEMORY_BYTES = 4_200L * 1024 * 1024

/** Un teléfono al que el vidrio en tiempo real le quita fluidez. */
fun isLowEndDevice(context: Context): Boolean {
    val manager = context.getSystemService(ActivityManager::class.java) ?: return false
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return manager.isLowRamDevice || memory.totalMem <= LOW_END_TOTAL_MEMORY_BYTES
}
