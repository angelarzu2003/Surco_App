package dev.angel.sonora.engine.playback.cast

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.Player
import java.security.SecureRandom

/**
 * Lo que este teléfono recuerda de la página del navegador: el código de 4 cifras (siempre el mismo, para que la dirección
 * no cambie y quede anclada en la Xbox) y la última dirección con la que una página sí tomó la música.
 */
internal class BrowserMemory(private val prefs: SharedPreferences) {

    /** La dirección de hoy comparada con la última que funcionó. */
    data class Seen(val known: Boolean, val moved: Boolean)

    fun code(): String = prefs.getString(CODE, null)?.takeIf { it.length == CODE_DIGITS }
        ?: (CODE_MIN + SecureRandom().nextInt(CODE_RANGE)).toString().also { prefs.edit { putString(CODE, it) } }

    fun seen(address: String): Seen {
        val last = prefs.getString(LAST_ADDRESS, null)
        return Seen(known = last == address, moved = last != null && last != address)
    }

    /** Una página tomó la música en esta dirección: la próxima vez se da por anclada (y se avisa si cambia). */
    fun remember(address: String) = prefs.edit { putString(LAST_ADDRESS, address) }

    companion object {
        private const val CODE = "browser_code"
        private const val LAST_ADDRESS = "browser_last_address"
        private const val CODE_DIGITS = 4
        private const val CODE_MIN = 1000
        private const val CODE_RANGE = 9000

        /** Las siguientes de la cola para "A continuación" (portadas de internet; las del teléfono no se mandan). */
        fun upcoming(player: Player, limit: Int): String {
            val timeline = player.currentTimeline
            if (timeline.isEmpty) return "[]"
            val items = mutableListOf<String>()
            var index = player.currentMediaItemIndex
            while (items.size < limit) {
                index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
                if (index == C.INDEX_UNSET) break
                val meta = player.getMediaItemAt(index).mediaMetadata
                val art = meta.artworkUri?.toString()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                items += WebJson.song(meta.title?.toString().orEmpty(), meta.artist?.toString().orEmpty(), null, art, meta.durationMs)
            }
            return items.joinToString(",", "[", "]")
        }
    }
}
