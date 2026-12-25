package dev.angel.sonora.core.ui.share

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Deja un archivo en Descargas: con MediaStore desde Android 10 (sin permisos); antes, directo a la carpeta. */
object SaveToDownloads {
    fun save(context: Context, name: String, mimeType: String, write: (OutputStream) -> Unit): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Sin lugar")
            var saved = false
            try {
                resolver.openOutputStream(uri)?.use(write) ?: throw IOException("Sin archivo")
                saved = true
            } finally {
                // Sin espacio a la mitad: que no quede en Descargas un archivo vacío con el nombre del bueno.
                if (!saved) resolver.delete(uri, null, null)
            }
        } else {
            @Suppress("DEPRECATION")
            val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
            File(folder, name).outputStream().use(write)
        }
        true
    } catch (
        // Sin espacio, sin permiso o un Descargas que no contesta: quien llama lo avisa.
        @Suppress("TooGenericExceptionCaught") _: Exception,
    ) {
        false
    }
}
