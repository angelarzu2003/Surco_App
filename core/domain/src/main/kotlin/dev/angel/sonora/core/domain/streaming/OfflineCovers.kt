package dev.angel.sonora.core.domain.streaming

import java.io.File

/** Las portadas de las canciones descargadas, guardadas en el teléfono: se ven sin red. */
fun interface OfflineCovers {
    /** La portada guardada de [url], sin importar en qué tamaño se pida; null si no es de algo descargado. */
    fun file(url: String): File?
}
