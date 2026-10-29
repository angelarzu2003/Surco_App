package dev.angel.sonora.core.data.library

import android.content.Context
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Carátulas descargadas por "Buscar carátulas": un archivo por imagen en el almacenamiento privado de la app (no
 * aparecen en la galería). El nombre sale de la URL, así que las canciones de un mismo álbum comparten el archivo.
 */
@Singleton
class ArtworkStore internal constructor(private val dir: File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.filesDir, DIR))

    /** Guarda la imagen (si no estaba) y devuelve el URI `file://` que se liga a la canción. */
    fun save(sourceUrl: String, bytes: ByteArray): String {
        dir.mkdirs()
        val file = File(dir, "${sha1(sourceUrl)}.jpg")
        if (!file.exists()) {
            // Primero a un temporal: una imagen a medio escribir nunca queda ligada a una canción.
            val partial = File(dir, "${file.name}.part")
            partial.writeBytes(bytes)
            partial.renameTo(file)
        }
        return file.toUri().toString()
    }

    fun isStored(uri: String?): Boolean = uri != null && uri.startsWith("file:") && uri.contains("/$DIR/")

    /** Borra las imágenes que ya ninguna canción usa (p. ej. si se borró el archivo de música). */
    fun prune(keep: Set<String>) {
        dir.listFiles()?.filter { it.toUri().toString() !in keep }?.forEach { it.delete() }
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        const val DIR = "artwork"
    }
}
