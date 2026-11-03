package dev.angel.sonora.feature.video

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dagger.hilt.android.AndroidEntryPoint
import dev.angel.sonora.core.ui.R
import javax.inject.Inject

/**
 * "Seguir sonando con la pantalla apagada": mientras un video suena, este servicio en primer plano (con su
 * notificación de reproducir/pausar) evita que Android corte el audio al apagar la pantalla o salir de la app.
 * Usa el mismo reproductor que la pantalla ([VideoPlayerHolder]); solo se inicia si la opción está encendida.
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class VideoPlaybackService : MediaSessionService() {

    @Inject lateinit var holder: VideoPlayerHolder

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        // Otra notificación y otro canal que la música: si no, las dos usarían el mismo número y se pisarían.
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.videos_playback_channel)
                .build(),
        )
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, VideoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, holder.player).setId(SESSION_ID).setSessionActivity(open).build().also {
            // Se inicia con startService (sin un control conectado): hay que darle la sesión para su notificación.
            addSession(it)
        }
    }

    /** Los controles del sistema y la propia app sí; una app cualquiera que se conecta por su cuenta, no. */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session.takeIf { VideoControllers.allows(this, controllerInfo) }

    /**
     * Quitar Sonora de recientes detiene el video (no queda sonando sin forma de pararlo), salvo que esté en la
     * ventana flotante: esa sigue a la vista y tiene su propia ✕ para cerrarla.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (VideoActivity.isFloating) return
        holder.player.pause()
        stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 2_002
        private const val CHANNEL_ID = "video_playback"
        private const val SESSION_ID = "sonora_video"

        fun start(context: Context) {
            context.startService(Intent(context, VideoPlaybackService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VideoPlaybackService::class.java))
        }
    }
}
