package dev.angel.sonora.core.domain.files

import java.io.File
import java.io.IOException

/**
 * Guarda [text] entero o nada: se escribe al lado y al final se cambia de nombre. Con `writeText`, si el teléfono se apagaba
 * o Android cerraba la app a media escritura, el archivo quedaba cortado y se perdía todo lo que traía.
 */
fun File.writeSafely(text: String) {
    parentFile?.mkdirs()
    val partial = File(parentFile, "$name.tmp")
    try {
        partial.outputStream().use { out ->
            out.write(text.toByteArray())
            // Los datos primero y el nombre después: si se apagaba justo entonces, quedaba el nombre con un archivo vacío.
            out.fd.sync()
        }
        if (!partial.renameTo(this)) {
            // Donde no se puede reemplazar uno que ya existe (Windows, algunas tarjetas).
            delete()
            if (!partial.renameTo(this)) throw IOException("No se pudo guardar $name")
        }
    } finally {
        partial.delete()
    }
}
