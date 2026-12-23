package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.ErrorReason

/** Un fallo que la app resolvió sola: cuándo, qué ([what]), por qué y el error en una línea. */
data class ProblemEntry(val atMs: Long, val what: ErrorCode, val reason: ErrorReason, val detail: String) {
    /** "LET-01·R02". */
    val code: String get() = problemCode(what, reason)
}

/** Cuántas veces pasó lo mismo desde que se empezó a contar, y en qué versión fue la última. */
data class ProblemCount(
    val what: ErrorCode,
    val reason: ErrorReason,
    val times: Int,
    val firstMs: Long,
    val lastMs: Long,
    val version: String,
) {
    val code: String get() = problemCode(what, reason)
}

fun problemCode(what: ErrorCode, reason: ErrorReason): String = "${what.code}·${reason.code}"

/**
 * Fallos que no se le muestran a la persona porque la app sigue adelante (una copia que no se pudo guardar, un respaldo
 * dañado): quedan anotados en el teléfono para saber qué pasó. No hay logs en producción, así que sin esto se pierden.
 * Solo salen del teléfono dentro del paquete de "Reportar un problema", y nunca llevan canciones ni listas.
 */
interface ProblemLog {
    fun record(what: ErrorCode, error: Throwable? = null, detail: String? = null)

    /** De lo más reciente a lo más viejo. */
    suspend fun recent(): List<ProblemEntry>

    /** Todo lo que ha fallado, primero lo grave y luego lo que más se repite. */
    suspend fun counts(): List<ProblemCount>
}
