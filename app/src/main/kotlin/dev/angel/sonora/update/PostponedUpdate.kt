package dev.angel.sonora.update

import android.content.Context
import androidx.core.content.edit

/**
 * "Más tarde" en el cuadro de versión nueva: esa versión no se vuelve a ofrecer en [SNOOZE_MS], aunque se cierre la
 * app o se entre muchas veces. Una versión más nueva que la pospuesta sí se avisa de inmediato.
 */
class PostponedUpdate(context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun postpone(version: String) = prefs.edit {
        putString(KEY_VERSION, version)
        putLong(KEY_UNTIL, now() + SNOOZE_MS)
    }

    fun isPostponed(version: String): Boolean = prefs.getString(KEY_VERSION, null) == version && now() < prefs.getLong(KEY_UNTIL, 0L)

    companion object {
        const val SNOOZE_MS = 12 * 60 * 60 * 1000L
        private const val PREFS = "update_prompt"
        private const val KEY_VERSION = "postponed_version"
        private const val KEY_UNTIL = "postponed_until"
    }
}
