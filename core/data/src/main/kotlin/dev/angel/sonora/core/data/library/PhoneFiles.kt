package dev.angel.sonora.core.data.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.Track
import java.io.FileNotFoundException
import javax.inject.Inject

/** Los archivos de música del teléfono, para borrar uno sin que haya nadie mirando la pantalla. */
fun interface PhoneFiles {
    fun delete(track: Track): PhoneDeletion
}

enum class PhoneDeletion {
    DONE,

    /** Android quiere que lo acepte el usuario. */
    ASKS,

    /** Ya no está o es otro archivo: no se tocó. La biblioteca se pone al día sola. */
    CHANGED,
}

/**
 * Android deja borrar sin preguntar lo de una carpeta elegida y, con «Acceso a todos los archivos», cualquier canción. Hasta
 * Android 9 basta el permiso de escritura.
 */
class ContentPhoneFiles @Inject constructor(@ApplicationContext private val context: Context) : PhoneFiles {

    private val resolver get() = context.contentResolver

    override fun delete(track: Track): PhoneDeletion {
        val uri = track.uri.toUri()
        return try {
            // Android puede volver a numerar las canciones: si con ese número hay ahora otro archivo, no se toca.
            val changed = track.sizeBytes != null && sizeOf(uri) != track.sizeBytes
            when {
                changed -> PhoneDeletion.CHANGED
                track.sizeBytes != null && delete(uri) -> PhoneDeletion.DONE
                else -> PhoneDeletion.ASKS
            }
        } catch (_: SecurityException) {
            PhoneDeletion.ASKS
        } catch (e: FileNotFoundException) {
            Faults.note(ErrorCode.LIBRARY_DELETE, e)
            PhoneDeletion.CHANGED
        } catch (
            // Los proveedores de archivos lanzan de todo.
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            Faults.note(ErrorCode.LIBRARY_DELETE, e)
            PhoneDeletion.ASKS
        }
    }

    private fun delete(uri: Uri): Boolean = if (DocumentsContract.isDocumentUri(context, uri)) {
        DocumentsContract.deleteDocument(resolver, uri)
    } else {
        resolver.delete(uri, null, null) > 0
    }

    private fun sizeOf(uri: Uri): Long? = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
    }
}
