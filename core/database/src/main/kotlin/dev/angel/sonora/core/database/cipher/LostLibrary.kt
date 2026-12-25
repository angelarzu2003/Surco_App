package dev.angel.sonora.core.database.cipher

import android.content.Context
import java.io.File

/**
 * Marca de que la biblioteca anterior no se pudo abrir (se dañó el archivo o se perdió su clave) y se empezó con una vacía.
 * Mientras exista, la vacía no se guarda encima de la copia de la carpeta Surco: primero se ofrece recuperarla. Vive junto
 * a la clave, fuera de los respaldos de Android.
 */
class LostLibrary(private val mark: File) {

    constructor(context: Context) : this(File(context.noBackupFilesDir, FILE))

    val isLost: Boolean get() = mark.exists()

    fun note() {
        mark.parentFile?.mkdirs()
        mark.createNewFile()
    }

    /** Ya se decidió: recuperar la copia o empezar de cero. */
    fun forget() {
        mark.delete()
    }

    private companion object {
        const val FILE = "sonora_db.perdida"
    }
}
