package dev.angel.sonora.core.data.library

import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * Los primeros segundos después de encender el teléfono, Android todavía no monta el almacenamiento: leer la música ahí
 * cerraba la app ("Volume external_primary not found") o podía dar una lista vacía, igual que si se hubiera borrado todo.
 */
internal object PhoneStorage {

    fun isReady(context: Context): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.VOLUME_EXTERNAL_PRIMARY in MediaStore.getExternalVolumeNames(context)
    } else {
        Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED
    }

    /** Lo que da [read] en cuanto haya almacenamiento; null si no lo hubo en [tries] intentos: no se sabe qué hay. */
    suspend fun <T : Any> whenReady(isReady: () -> Boolean, tries: Int = TRIES, wait: Duration = 1.seconds, read: () -> T): T? {
        repeat(tries) {
            if (isReady()) {
                try {
                    return read()
                } catch (_: IllegalArgumentException) {
                    // Montado, pero MediaStore aún no lo reconoce.
                }
            }
            delay(wait)
        }
        return null
    }

    private const val TRIES = 30
}
