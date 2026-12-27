package dev.angel.sonora.core.data.library

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject

/** Lo que se sabe de la imagen que trae un archivo de música. */
sealed interface OwnPicture {
    /** Trae una; [mark] es igual en dos archivos que traen la misma. */
    data class Found(val mark: Int) : OwnPicture

    data object None : OwnPicture

    /** Esta vez no se pudo abrir el archivo: no es lo mismo que no traer imagen. */
    data object Unknown : OwnPicture
}

/** De dónde sale la imagen que Android enseña como portada de una canción (su URI de MediaStore). */
interface SongPictures {
    /** La que trae el archivo adentro. */
    fun own(uri: String): OwnPicture

    /** ¿En su carpeta hay una imagen que se llama como portada ("cover.jpg", "folder.jpg")? */
    fun hasNamedCover(uri: String): Boolean

    /** Un archivo sin imagen propia: ¿la que Android tomó de la carpeta es casi cuadrada, como una portada? */
    fun isSquare(uri: String): Boolean
}

/** [SongPictures] con el permiso de música: no ve las fotos, solo si existe un archivo con cierto nombre. */
class AndroidSongPictures @Inject constructor(@ApplicationContext private val context: Context) : SongPictures {

    override fun own(uri: String): OwnPicture {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri.toUri())
            retriever.embeddedPicture?.let { OwnPicture.Found(it.contentHashCode()) } ?: OwnPicture.None
        } catch (
            // Archivo dañado o borrado, tarjeta fuera, o el lector de Android que se reinicia por culpa de otro archivo.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: RuntimeException,
        ) {
            OwnPicture.Unknown
        } finally {
            try {
                retriever.release()
            } catch (
                @Suppress("SwallowedException") e: IOException,
            ) {
                // Ya se leyó lo que se iba a leer.
            }
        }
    }

    override fun hasNamedCover(uri: String): Boolean {
        // La ruta no se abre: solo sirve para preguntar por esos nombres, y para eso no hace falta el permiso de fotos.
        @Suppress("DEPRECATION")
        val path = context.contentResolver.query(uri.toUri(), arrayOf(MediaStore.Audio.Media.DATA), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        val folder = path?.let { File(it).parentFile } ?: return false
        return COVER_NAMES.any { name -> COVER_TYPES.any { File(folder, "$name.$it").exists() } }
    }

    override fun isSquare(uri: String): Boolean = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val image = PhoneCover.of(uri.substringAfterLast('/')).toUri()
        context.contentResolver.openInputStream(image)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        isSquare(bounds.outWidth, bounds.outHeight)
    } catch (_: IOException) {
        // En su carpeta no hay ninguna imagen.
        false
    }

    internal companion object {
        /** Una portada escaneada puede no ser exacta; una foto mide 4:3 o más alargada. */
        private const val MAX_RATIO = 1.2f

        /** Android solo mira .jpg y .png, y no distingue mayúsculas. */
        private val COVER_TYPES = listOf("jpg", "png")
        private val COVER_NAMES = listOf("cover", "folder", "front", "album", "albumart", "artwork", "portada", "caratula", "carátula")

        fun isSquare(width: Int, height: Int): Boolean =
            minOf(width, height) > 0 && maxOf(width, height) <= minOf(width, height) * MAX_RATIO
    }
}
