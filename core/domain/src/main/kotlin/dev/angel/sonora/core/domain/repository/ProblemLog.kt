package dev.angel.sonora.core.domain.repository

/** Un fallo que la app resolvió sola: cuándo, en qué tarea ([where]) y el error en una línea. */
data class ProblemEntry(val atMs: Long, val where: String, val error: String)

/**
 * Fallos que no se le muestran a la persona porque la app sigue adelante (una copia que no se pudo guardar, un respaldo
 * dañado): quedan anotados en el teléfono para saber qué pasó. No hay logs en producción, así que sin esto se pierden.
 * Solo salen del teléfono dentro del archivo técnico de "Reportar un problema", y nunca llevan canciones ni listas.
 */
interface ProblemLog {
    fun record(where: String, error: Throwable)

    /** De lo más reciente a lo más viejo. */
    suspend fun recent(): List<ProblemEntry>
}
