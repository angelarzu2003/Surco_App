package dev.angel.sonora.shortcuts

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dev.angel.sonora.MainActivity
import dev.angel.sonora.R

/**
 * Los accesos que salen al mantener presionado el icono de Surco, en el orden en que se ven. Se publican al abrir la app y
 * no en un archivo: ahí hay que escribir el nombre del paquete y el de la experimental es otro.
 */
enum class AppShortcut(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    SEARCH(R.string.shortcut_search, R.drawable.ic_shortcut_search),
    LIKED(R.string.shortcut_liked, R.drawable.ic_shortcut_liked),
    SHUFFLE(R.string.shortcut_shuffle, R.drawable.ic_shortcut_shuffle),
    RESUME(R.string.shortcut_resume, R.drawable.ic_shortcut_resume),
    ;

    val action: String get() = "$ACTION$name"

    private fun info(context: Context): ShortcutInfoCompat = ShortcutInfoCompat.Builder(context, name)
        .setShortLabel(context.getString(label))
        .setIcon(IconCompat.createWithResource(context, icon))
        .setIntent(Intent(context, MainActivity::class.java).setAction(action))
        .setRank(ordinal)
        .build()

    companion object {
        private const val ACTION = "dev.angel.sonora.acceso."

        /** El acceso con el que se abrió la app; null si se abrió de otra forma. */
        fun of(intent: Intent?): AppShortcut? = entries.firstOrNull { it.action == intent?.action }

        /** Se repite en cada arranque: así cambian de idioma con el teléfono. Fuera del hilo principal. */
        fun publish(context: Context) {
            ShortcutManagerCompat.setDynamicShortcuts(context, entries.map { it.info(context) })
        }
    }
}
