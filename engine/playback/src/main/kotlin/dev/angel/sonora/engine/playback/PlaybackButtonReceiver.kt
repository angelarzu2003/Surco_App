package dev.angel.sonora.engine.playback

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver

/**
 * ▶ en los audífonos, el Bluetooth o el auto con Surco cerrado: abre el servicio y sigue donde te quedaste
 * (`onPlaybackResumption` de [PlaybackService]). Sin una cola guardada no se abre nada: Android exige que un servicio
 * que arranca así empiece a sonar enseguida.
 */
@OptIn(UnstableApi::class)
class PlaybackButtonReceiver : MediaButtonReceiver() {
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean = LastSession.exists(context)

    companion object {
        /**
         * ▶ del widget con Surco cerrado: lo mismo que el de los audífonos, así suena sin abrir la app. Se llama en el momento
         * del toque: es cuando Android deja arrancar el servicio desde fuera de la app. false = no hay nada que retomar.
         */
        fun playLast(context: Context): Boolean {
            if (!LastSession.exists(context)) return false
            val press = Intent(Intent.ACTION_MEDIA_BUTTON)
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
            PlaybackButtonReceiver().onReceive(context, press)
            return true
        }
    }
}
