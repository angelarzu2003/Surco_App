package dev.angel.sonora.core.data.library

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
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

    /**
     * ¿Están montadas todas las tarjetas SD puestas? La SD tarda más que la memoria del teléfono; mientras, MediaStore no
     * dice nada de sus canciones y parecían borradas (se perdían sus "Me gusta" y su lugar en las listas).
     */
    fun cardsReady(context: Context): Boolean {
        val manager = context.getSystemService(StorageManager::class.java) ?: return true
        val cards = manager.storageVolumes.filter { it.isRemovable && !it.isPrimary }.map { Card(it.uuid?.lowercase(), it.state) }
        val known = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.getExternalVolumeNames(context) else null
        return cards.none { it.isPending(known) }
    }

    /** Las memorias con las que se cuenta ahora mismo, con el nombre que les da MediaStore. */
    fun mounted(context: Context): Set<String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return MediaStore.getExternalVolumeNames(context)
        val manager = context.getSystemService(StorageManager::class.java) ?: return emptySet()
        return manager.storageVolumes
            .filter { it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY }
            .mapNotNullTo(HashSet()) { if (it.isPrimary) PRIMARY else it.uuid?.lowercase() }
    }

    /** Antes de Android 10 MediaStore no dice la memoria: sale de la ruta ("/storage/1234-ABCD/Music/a.mp3"). */
    fun volumeOf(path: String): String = CARD_PATH.find(path)?.groupValues?.get(1)?.lowercase() ?: PRIMARY

    /** Una tarjeta puesta: su nombre en MediaStore (null si Android aún no lo sabe) y su estado (`Environment.MEDIA_*`). */
    internal data class Card(val name: String?, val state: String) {
        /** [known]: los volúmenes que MediaStore ya reconoce (null antes de Android 10). Una que se sacó no está pendiente. */
        fun isPending(known: Set<String>?): Boolean = when (state) {
            Environment.MEDIA_CHECKING, Environment.MEDIA_UNMOUNTED, Environment.MEDIA_EJECTING -> true
            Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY -> known != null && name != null && name !in known
            else -> false
        }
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

    private val CARD_PATH = Regex("^/storage/([0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})/")

    /** Como `MediaStore.VOLUME_EXTERNAL_PRIMARY`, que solo existe desde Android 10. */
    private const val PRIMARY = "external_primary"
    private const val TRIES = 30
}
