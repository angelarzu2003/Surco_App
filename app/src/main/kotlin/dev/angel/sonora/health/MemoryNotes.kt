package dev.angel.sonora.health

/**
 * Qué avisos de memoria de Android van al registro. Con poca memoria, Android repite el mismo hasta veinte veces por
 * segundo: 175 renglones iguales en una prueba (24/12/2026), que sacaban del registro lo que sí explica un fallo. De
 * cada nivel se anota uno por minuto.
 */
internal class MemoryNotes {
    private val noted = HashMap<Int, Long>()

    fun isNew(level: Int, nowMs: Long): Boolean {
        val last = noted[level]
        val isNew = last == null || nowMs - last >= QUIET_MS
        if (isNew) noted[level] = nowMs
        return isNew
    }

    private companion object {
        const val QUIET_MS = 60_000L
    }
}
