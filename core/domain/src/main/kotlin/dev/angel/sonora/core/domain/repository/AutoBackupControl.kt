package dev.angel.sonora.core.domain.repository

/** Copia automática semanal de Me gusta y listas (el trabajo de Android que la hace). */
interface AutoBackupControl {
    fun schedule(enabled: Boolean)

    fun runNow()
}
