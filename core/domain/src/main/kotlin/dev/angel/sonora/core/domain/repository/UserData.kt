package dev.angel.sonora.core.domain.repository

import java.io.File

/** Lo que hay guardado en la carpeta de Sonora, para preguntar si se usa al instalar desde cero. */
data class SavedUserData(val likes: Int, val playlists: Int, val plays: Int, val savedAtMs: Long)

/**
 * La carpeta `Sonora/` del almacenamiento: Me gusta, listas, historial y ajustes que sobreviven a desinstalar o
 * reinstalar la app (ADR 0029). Necesita "Acceso a todos los archivos" (Android 11+) o el permiso de almacenamiento
 * (Android 10 o menos): sin él no hace nada y la app funciona como antes.
 */
interface UserDataFolder {
    /** Hay permiso para leer y escribir la carpeta. */
    val hasAccess: Boolean

    /** El nombre de la carpeta como se ve en el administrador de archivos ("Surco", "Surco Exp"). Sin leer el disco. */
    val folderName: String

    /** La carpeta en el almacenamiento ("Surco", "Surco Exp"); null sin permiso. La IA guarda sus modelos en `ia/`. */
    val rootDir: File? get() = null

    /** Lo guardado en la carpeta; null si no hay datos (o no hay permiso). */
    suspend fun saved(): SavedUserData?

    /** Escribe ya los datos actuales; la copia anterior pasa a `anteriores/` (se guardan 3). */
    suspend fun save()

    /** Empieza a guardar solo: tras cada cambio (agrupando los seguidos) y al salir de la app. */
    fun startAutoSave()

    /** Guarda en segundo plano sin esperar (al salir de la app: lo escuchado desde el último guardado no se pierde). */
    fun saveSoon()

    /** Recupera Me gusta, listas, historial, ajustes y descargas de la carpeta, sin borrar lo que ya hay. */
    suspend fun restore(): BackupSummary

    /**
     * Se empezó a recuperar datos (de la carpeta o de un respaldo) y todavía no termina. Se recuerda aunque la app se cierre a
     * la mitad: lo que hay entonces está incompleto y no se debe guardar encima de lo bueno.
     */
    var restoring: Boolean

    /**
     * La biblioteca de antes no se pudo abrir (se dañó o se perdió su clave) y la app empezó vacía. Hasta que se decida qué
     * hacer ([forgetLoss]) no se guarda encima de la copia de la carpeta. Abre la base: antes de eso no se sabe.
     */
    suspend fun libraryLost(): Boolean

    /** Ya se recuperó la copia o se eligió empezar de cero. */
    fun forgetLoss()

    /** Borra las copias de `anteriores/`: al dejar fuera el historial todavía lo tenían. */
    suspend fun clearPrevious()

    /** "No, iniciar desde 0": aparta los datos guardados (se renombran, no se borran). */
    suspend fun setAside()

    /** Carpeta de descargas visible (`Surco/`) si hay permiso y no se apagó; si no, null. */
    suspend fun downloadsDirectory(): File?

    /** El archivo es una descarga dentro de `Surco/` (aunque la opción ya no esté activa). */
    fun isInDownloads(file: File): Boolean

    /** Junta en `Surco/` lo que quedó en las subcarpetas de versiones anteriores. */
    suspend fun gatherDownloads() = Unit
}
