package dev.angel.sonora.core.domain.repository

import kotlinx.coroutines.flow.Flow

/** Copia automática semanal de Me gusta y listas (el trabajo de Android que la hace). */
interface AutoBackupControl {
    fun schedule(enabled: Boolean)

    fun runNow()

    /** true si la última copia pedida con [runNow] no se pudo guardar (carpeta borrada o permiso retirado). */
    val lastRunFailed: Flow<Boolean>
}
