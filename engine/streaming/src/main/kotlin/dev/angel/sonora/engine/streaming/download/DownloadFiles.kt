package dev.angel.sonora.engine.streaming.download

import android.content.Context
import android.os.storage.StorageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.DownloadNames
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.security.DownloadCipher
import java.io.File
import java.io.IOException
import javax.inject.Inject

/**
 * Dónde viven las descargas: el almacenamiento privado de la app o, con permiso, `Surco/`
 * (visible, sin cifrar, sobrevive a desinstalar; ADR 0029). El nombre sale de [DownloadNames]; el título nunca se usa
 * como ruta, así no hay escritura fuera (`../`).
 */
class DownloadFiles @Inject constructor(@ApplicationContext private val context: Context, private val folder: UserDataFolder) {

    /** La carpeta privada (siempre disponible). */
    val directory: File get() = File(context.filesDir, DIRECTORY).apply { mkdirs() }

    /**
     * Lo que de verdad se puede usar en [dir]: lo libre más la caché de otras apps que Android puede borrar
     * (`StorageManager.getAllocatableBytes`). Con solo lo libre, a veces decía "sin espacio" con caché de sobra.
     */
    fun freeBytes(dir: File = directory): Long = try {
        val storage = context.getSystemService(StorageManager::class.java)
        maxOf(dir.usableSpace, storage.getAllocatableBytes(storage.getUuidForPath(dir)))
    } catch (_: IOException) {
        dir.usableSpace
    } catch (_: IllegalArgumentException) {
        dir.usableSpace
    }

    /**
     * Antes de escribir: que haya [bytes] libres en [dir]. Si no alcanza con lo libre, Android borra caché de otras apps
     * hasta tenerlos (`allocateBytes`); false si ni así.
     */
    fun reserve(dir: File, bytes: Long): Boolean {
        if (dir.usableSpace >= bytes) return true
        return try {
            val storage = context.getSystemService(StorageManager::class.java)
            storage.allocateBytes(storage.getUuidForPath(dir), bytes)
            true
        } catch (e: IOException) {
            Faults.note(ErrorCode.DOWNLOAD_RESERVE, e)
            false
        } catch (e: IllegalArgumentException) {
            Faults.note(ErrorCode.DOWNLOAD_RESERVE, e)
            false
        }
    }

    /** Dónde va la próxima descarga. */
    suspend fun current(): File = folder.downloadsDirectory() ?: directory

    /** En `Surco/` no se cifra: la idea es que el archivo sirva aunque se borre la app. */
    fun isShared(directory: File): Boolean = directory.canonicalFile != this.directory.canonicalFile

    fun target(
        source: TrackSource,
        sourceId: String,
        mimeType: String?,
        encrypted: Boolean = false,
        directory: File = this.directory,
    ): File {
        val name = "${baseName(source, sourceId)}.${extensionFor(mimeType)}"
        return File(directory, if (encrypted) "$name.${DownloadCipher.EXTENSION}" else DownloadNames.saved(name))
    }

    /** El archivo a medias va junto al definitivo: renombrar entre la memoria privada y la compartida no funciona. */
    fun partial(source: TrackSource, sourceId: String, directory: File = this.directory): File =
        File(directory, "${baseName(source, sourceId)}.$PARTIAL")

    /**
     * Pasa una descarga de la memoria privada a [target] y devuelve dónde quedó; null si no hay nada que pasar. El
     * original sigue en su sitio: se borra cuando el registro ya apunta al nuevo. Las cifradas se quedan (se pidieron así).
     */
    fun copyToShared(path: String, target: File, reserveBytes: Long): File? {
        val from = File(path)
        val mine = from.canonicalFile.parentFile == directory.canonicalFile
        if (!mine || !from.isFile || DownloadCipher.isEncrypted(path)) return null
        if (!reserve(target, from.length() + reserveBytes)) return null
        val partial = File(target, "${from.name}.$MOVING")
        val done = File(target, DownloadNames.saved(from.name))
        try {
            from.copyTo(partial, overwrite = true)
            if (partial.length() == from.length() && partial.renameTo(done)) return done
        } finally {
            partial.delete()
        }
        return null
    }

    suspend fun deletePartials(source: TrackSource, sourceId: String) {
        listOfNotNull(directory, folder.downloadsDirectory()).forEach { partial(source, sourceId, it).delete() }
    }

    /** Borra el archivo solo si está dentro de una de las carpetas de descargas. */
    fun deleteIfOwned(path: String?) {
        val file = path?.let(::File) ?: return
        if (file.canonicalFile.parentFile == directory.canonicalFile || folder.isInDownloads(file)) file.delete()
    }

    companion object {
        private const val DIRECTORY = "downloads"
        private const val PARTIAL = "part"
        private const val MOVING = "moving"

        fun baseName(source: TrackSource, sourceId: String): String = DownloadNames.baseName(source, sourceId)

        fun extensionFor(mimeType: String?): String = DownloadNames.extensionFor(mimeType)
    }
}
