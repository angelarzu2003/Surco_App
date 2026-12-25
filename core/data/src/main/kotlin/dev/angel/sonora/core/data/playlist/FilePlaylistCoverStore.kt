package dev.angel.sonora.core.data.playlist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.repository.PlaylistCoverStore
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Copia la imagen elegida a la carpeta privada de la app, reducida a [MAX_SIDE_PX] px:
 * no se guarda el archivo original (puede ser enorme o malicioso) y el nombre lo genera la app
 * a partir del id, nunca a partir del nombre del archivo.
 */
@Singleton
class FilePlaylistCoverStore @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) : PlaylistCoverStore {

    private val dir: File get() = File(context.filesDir, COVERS_DIR).apply { mkdirs() }

    /** Las pruebas lo reemplazan para simular el teléfono lleno. */
    internal var compress: (Bitmap, OutputStream) -> Boolean = { bitmap, output ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
    }

    override suspend fun import(playlistId: PlaylistId, sourceUri: String): String? = withContext(io) {
        val bitmap = decodeScaled(sourceUri) ?: return@withContext null
        // El nombre cambia en cada importación para que la caché de imágenes no muestre la anterior.
        val file = File(dir, "${playlistId.value}_${System.currentTimeMillis()}.jpg")
        try {
            // Con el teléfono lleno no lanza nada: solo dice que no pudo.
            if (!file.outputStream().use { compress(bitmap, it) }) throw IOException("La portada no se escribió completa")
            // La anterior se borra cuando la nueva ya está completa: si no, una falla dejaba la lista sin ninguna.
            covers(playlistId).filter { it.name != file.name }.forEach { it.delete() }
            file.toUri().toString()
        } catch (e: IOException) {
            Faults.note(ErrorCode.PLAYLIST_COVER, e)
            file.delete()
            null
        } finally {
            bitmap.recycle()
        }
    }

    override suspend fun delete(playlistId: PlaylistId) = withContext(io) { covers(playlistId).forEach { it.delete() } }

    private fun covers(playlistId: PlaylistId): List<File> =
        dir.listFiles { f -> f.name.startsWith("${playlistId.value}_") }.orEmpty().toList()

    private fun decodeScaled(sourceUri: String): Bitmap? {
        val uri = sourceUri.toUri()
        val resolver = context.contentResolver
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
            }
            val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                ?: return null
            scaleDown(decoded)
        } catch (
            // La imagen la presta otra app (la galería, la nube…) y puede fallar de muchas formas: la lista se queda como
            // estaba y se avisa que no se pudo.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.PLAYLIST_COVER, e)
            null
        }
    }

    private fun scaleDown(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= MAX_SIDE_PX) return bitmap
        val scale = MAX_SIDE_PX.toFloat() / longest
        // Una imagen larguísima y muy angosta daría 0 de ancho.
        val scaled = bitmap.scale((bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1))
        if (scaled != bitmap) bitmap.recycle()
        return scaled
    }

    companion object {
        private const val COVERS_DIR = "covers"
        private const val MAX_SIDE_PX = 1024
        private const val JPEG_QUALITY = 90

        /** Potencia de 2 más grande que deja el lado mayor en al menos [MAX_SIDE_PX]. */
        fun sampleSize(width: Int, height: Int): Int {
            var sample = 1
            while (maxOf(width, height) / (sample * 2) >= MAX_SIDE_PX) sample *= 2
            return sample
        }
    }
}
