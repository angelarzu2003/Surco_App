package dev.angel.sonora.core.data.library

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.time.Duration.Companion.days

/**
 * Cuándo se vio por última vez cada tarjeta SD con música. Sacarla (para copiarle canciones, o al cambiar de funda) no es
 * borrar su música: antes se perdían sus "Me gusta" y su lugar en las listas. Si en [KEEP] no vuelve, se da por perdida.
 */
class MemoryCards @Inject constructor(@ApplicationContext context: Context) {
    private val lastSeen by lazy { context.getSharedPreferences(FILE, Context.MODE_PRIVATE) }

    /** De las que tienen canciones guardadas ([known]), las que no están [mounted] pero se vieron hace poco. */
    fun away(known: Set<String>, mounted: Set<String>, nowMs: Long = System.currentTimeMillis()): Set<String> {
        val missing = known - mounted
        // Sin fecha, o con una del futuro (el reloj estaba mal): el plazo empieza ahora.
        val undated = missing.filter { lastSeen.getLong(it, Long.MAX_VALUE) > nowMs }
        lastSeen.edit { (mounted + undated).forEach { putLong(it, nowMs) } }
        return missing.filterTo(HashSet()) { nowMs - lastSeen.getLong(it, nowMs) <= KEEP.inWholeMilliseconds }
    }

    private companion object {
        const val FILE = "memory_cards"
        val KEEP = 30.days
    }
}
