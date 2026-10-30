package dev.angel.sonora.core.domain.repository

/** Lo que se copió: [missing] son canciones de la copia que no están en este teléfono ni en un catálogo. */
data class BackupSummary(val likes: Int, val playlists: Int, val missing: Int = 0)

/**
 * Copia de seguridad de los Me gusta y las listas en un archivo que elige el usuario (URI de contenido). Sirve para
 * pasarlos entre la versión estable y la experimental, o a otro teléfono. Las canciones del teléfono se reconocen por
 * su id (mismo teléfono) o por título, artista y duración; las de internet se vuelven a guardar con su catálogo.
 */
interface LibraryBackup {
    suspend fun export(destination: String): BackupSummary

    /** Agrega lo de la copia sin borrar nada: las listas con un nombre que ya existe no se duplican. */
    suspend fun import(source: String): BackupSummary
}
