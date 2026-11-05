package dev.angel.sonora.update

import android.content.Context
import androidx.core.content.edit
import java.security.MessageDigest
import java.util.UUID

/**
 * Clave de un solo uso para la notificación "Surco X disponible". MainActivity está exportada (es la del lanzador), así
 * que cualquier app podía abrirla con la acción de actualizar y hacer que se descargara e instalara sola. Ahora solo la
 * notificación real lleva la clave vigente, y se gasta al usarla.
 */
internal object UpdateIntentToken {
    const val EXTRA = "dev.angel.sonora.extra.UPDATE_TOKEN"
    private const val PREFS = "update_intent"
    private const val KEY = "token"

    fun issue(context: Context): String = UUID.randomUUID().toString().also { token ->
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY, token) }
    }

    /** true solo con la clave vigente (comparada en tiempo constante); después ya no sirve. */
    fun consume(context: Context, token: String?): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val expected = prefs.getString(KEY, null)
        if (token.isNullOrEmpty() || expected == null || !MessageDigest.isEqual(token.toByteArray(), expected.toByteArray())) return false
        prefs.edit { remove(KEY) }
        return true
    }
}
