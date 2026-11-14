package dev.angel.sonora.core.domain.repository

/**
 * El último cierre inesperado de la app, guardado en el teléfono hasta que se manda a soporte con "Reportar un
 * problema" o se descarta. Solo la versión, el teléfono y el error: nada de canciones ni listas.
 */
interface CrashLog {
    /** El reporte del último cierre; null si no hubo o ya se mandó. */
    suspend fun pending(): String?

    fun discard()
}
