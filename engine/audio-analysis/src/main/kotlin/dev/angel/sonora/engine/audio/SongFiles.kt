package dev.angel.sonora.engine.audio

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Abre el archivo de una canción del teléfono. Con la tarjeta fuera o la carpeta borrada, cada proveedor de archivos lanza
 * lo que quiere (IllegalArgumentException, IllegalStateException…): aquí todo es "no se pudo leer". Sin permiso sigue
 * siendo SecurityException.
 */
internal fun Context.openSong(uri: Uri, mode: String): ParcelFileDescriptor = try {
    contentResolver.openFileDescriptor(uri, mode)
} catch (e: SecurityException) {
    throw e
} catch (
    @Suppress("TooGenericExceptionCaught") e: RuntimeException,
) {
    throw IOException(e.message, e)
} ?: throw FileNotFoundException("no se pudo abrir")

/**
 * Cambia un archivo con [edit] sin arriesgarlo. El motor lo vuelve a escribir entero: si fallaba a la mitad (sin espacio, un
 * error suyo con ese archivo), la canción quedaba cortada. Antes se guarda una copia en [backup] y, si algo sale mal y el
 * archivo cambió, se regresa como estaba.
 */
internal fun <T> editWithBackup(backup: File, read: () -> InputStream, write: () -> OutputStream, edit: () -> T): T {
    var keepBackup = false
    try {
        read().use { input -> backup.outputStream().use(input::copyTo) }
        return try {
            edit()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // Mientras no se haya regresado, la copia es lo único que queda de la canción.
            keepBackup = true
            if (!sameContent(read(), backup.inputStream())) backup.inputStream().use { input -> write().use(input::copyTo) }
            keepBackup = false
            throw e
        }
    } finally {
        if (!keepBackup) backup.delete()
    }
}

private fun sameContent(first: InputStream, second: InputStream): Boolean {
    first.buffered().use { a ->
        second.buffered().use { b ->
            do {
                val byte = a.read()
                if (byte != b.read()) return false
            } while (byte >= 0)
        }
    }
    return true
}
