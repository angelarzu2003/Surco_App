package dev.angel.sonora.engine.playback

import android.content.Context
import android.content.Intent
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
}
