package dev.angel.sonora.engine.streaming.download

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.DownloadNames
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.security.DownloadCipher
import java.io.File
import javax.inject.Inject

/**
 * Dónde viven las descargas: el almacenamiento privado de la app o, si el usuario lo eligió, `Sonora/Descargas`
 * (visible, sin cifrar, sobrevive a desinstalar; ADR 0029). El nombre sale de [DownloadNames]; el título nunca se usa
 * como ruta, así no hay escritura fuera (`../`).
 */
class DownloadFiles @Inject constructor(@ApplicationContext private val context: Context, private val folder: UserDataFolder) {

    /** La carpeta privada (siempre disponible). */
    val directory: File get() = File(context.filesDir, DIRECTORY).apply { mkdirs() }

    /** Dónde va la próxima descarga. */
    suspend fun current(): File = folder.downloadsDirectory() ?: directory

    /** En `Sonora/Descargas` no se cifra: la idea es que el archivo sirva aunque se borre la app. */
    fun isShared(directory: File): Boolean = directory.canonicalFile != this.directory.canonicalFile

    fun target(
        source: TrackSource,
        sourceId: String,
        mimeType: String?,
        encrypted: Boolean = false,
        directory: File = this.directory,
    ): File {
        val name = "${baseName(source, sourceId)}.${extensionFor(mimeType)}"
        return File(directory, if (encrypted) "$name.${DownloadCipher.EXTENSION}" else name)
    }

    /** El archivo a medias va junto al definitivo: renombrar entre la memoria privada y la compartida no funciona. */
    fun partial(source: TrackSource, sourceId: String, directory: File = this.directory): File =
        File(directory, "${baseName(source, sourceId)}.$PARTIAL")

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

        fun baseName(source: TrackSource, sourceId: String): String = DownloadNames.baseName(source, sourceId)

        fun extensionFor(mimeType: String?): String = DownloadNames.extensionFor(mimeType)
    }
}
