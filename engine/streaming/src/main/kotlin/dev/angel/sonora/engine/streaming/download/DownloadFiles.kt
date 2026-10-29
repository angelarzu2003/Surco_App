package dev.angel.sonora.engine.streaming.download

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.security.DownloadCipher
import java.io.File
import javax.inject.Inject

/**
 * Dónde viven las descargas: almacenamiento privado de la app. El nombre se genera desde la fuente y el
 * id (solo letras, números, - y _); el título nunca se usa como ruta, así no hay escritura fuera (`../`).
 */
class DownloadFiles @Inject constructor(@ApplicationContext private val context: Context) {

    val directory: File get() = File(context.filesDir, DIRECTORY).apply { mkdirs() }

    fun target(source: TrackSource, sourceId: String, mimeType: String?, encrypted: Boolean = false): File {
        val name = "${baseName(source, sourceId)}.${extensionFor(mimeType)}"
        return File(directory, if (encrypted) "$name.${DownloadCipher.EXTENSION}" else name)
    }

    fun partial(source: TrackSource, sourceId: String): File = File(directory, "${baseName(source, sourceId)}.part")

    /** Borra el archivo solo si está dentro de la carpeta de descargas. */
    fun deleteIfOwned(path: String?) {
        val file = path?.let(::File) ?: return
        if (file.canonicalFile.parentFile == directory.canonicalFile) file.delete()
    }

    companion object {
        private const val DIRECTORY = "downloads"
        private val UNSAFE = Regex("[^A-Za-z0-9_-]")

        fun baseName(source: TrackSource, sourceId: String): String = "${source.key}_${sourceId.replace(UNSAFE, "_")}"

        fun extensionFor(mimeType: String?): String {
            val mime = mimeType?.lowercase().orEmpty()
            return when {
                "flac" in mime -> "flac"
                "webm" in mime -> "webm"
                "opus" in mime || "ogg" in mime -> "ogg"
                "mp4" in mime || "m4a" in mime || "aac" in mime -> "m4a"
                "wav" in mime -> "wav"
                else -> "mp3"
            }
        }
    }
}
