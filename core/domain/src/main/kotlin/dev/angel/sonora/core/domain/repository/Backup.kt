package dev.angel.sonora.core.domain.repository

/**
 * Lo que se copió: [missing] son canciones de la copia que no están en este teléfono ni en un catálogo; [completed],
 * listas que ya existían con ese nombre y recibieron las canciones que les faltaban.
 */
data class BackupSummary(val likes: Int, val playlists: Int, val missing: Int = 0, val completed: Int = 0)

/** Lo que trae una copia antes de importarla. [phoneSongs]: canciones del teléfono, que necesitan su biblioteca para enlazarse. */
data class BackupPreview(val likes: Int, val playlists: Int, val phoneSongs: Int)

/**
 * Copia de seguridad de los Me gusta y las listas en un archivo que elige el usuario (URI de contenido). Sirve para
 * pasarlos entre la versión estable y la experimental, o a otro teléfono. Las canciones del teléfono se reconocen por
 * su id (mismo teléfono) o por título, artista y duración; las de internet se vuelven a guardar con su catálogo.
 */
interface LibraryBackup {
    /** Sin elegir nada: Android 10 o más nuevo deja escribir en Descargas sin permisos. */
    val canSaveToDevice: Boolean

    suspend fun export(destination: String): BackupSummary

    /** Guarda en Descargas/Sonora, donde sobrevive a desinstalar la app; reemplaza la copia anterior de este archivo. */
    suspend fun saveToDevice(): BackupSummary

    /** @throws java.io.IOException si el archivo no es una copia de Sonora. */
    suspend fun inspect(source: String): BackupPreview

    /** Agrega lo de la copia sin borrar nada: las listas con un nombre que ya existe no se duplican. */
    suspend fun import(source: String): BackupSummary
}
