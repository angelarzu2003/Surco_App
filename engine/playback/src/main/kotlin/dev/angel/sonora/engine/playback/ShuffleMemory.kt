package dev.angel.sonora.engine.playback

import android.content.Context
import androidx.core.content.edit

/**
 * El aleatorio encendido y el orden original de la cola, para que sigan al cerrar y abrir la app: la cola vuelve ya
 * barajada ([LastSession]) y sin esto el botón salía apagado y no había forma de volver al orden de la lista.
 */
internal class ShuffleMemory(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** [order]: el lugar de cada entrada de la cola ([MediaIds.instance]). */
    fun save(enabled: Boolean, order: Map<String, Int>) = prefs.edit {
        putBoolean(KEY_ENABLED, enabled)
        if (enabled) putString(KEY_ORDER, encode(order)) else remove(KEY_ORDER)
    }

    /** El orden original si el aleatorio quedó encendido; null si estaba apagado. */
    fun read(): Map<String, Int>? = if (prefs.getBoolean(KEY_ENABLED, false)) decode(prefs.getString(KEY_ORDER, null)) else null

    internal companion object {
        private const val PREFS = "aleatorio"
        private const val KEY_ENABLED = "encendido"
        private const val KEY_ORDER = "orden"
        private const val SEPARATOR = "\n"

        /** Una cola enorme no se guarda entera (la guardada tampoco: ver [LastSession.MAX_ITEMS]). */
        private const val MAX_ITEMS = 2_000

        fun encode(order: Map<String, Int>): String = order.entries.sortedBy { it.value }.take(MAX_ITEMS).joinToString(SEPARATOR) { it.key }

        /** Hasta la 3.0.1 se guardaba el id entero, con su canción. */
        fun decode(saved: String?): Map<String, Int> =
            saved.orEmpty().split(SEPARATOR).filter { it.isNotBlank() }.mapIndexed { index, id -> MediaIds.instance(id) to index }.toMap()
    }
}
