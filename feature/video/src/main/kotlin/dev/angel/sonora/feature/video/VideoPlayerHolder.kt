package dev.angel.sonora.feature.video

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.streaming.YouTubeStreamHeaders
import javax.inject.Inject
import javax.inject.Singleton

/**
 * El reproductor de videos, uno para toda la app: lo usan la pantalla de videos y el servicio que sigue sonando con la
 * pantalla apagada ([VideoPlaybackService]). Pide el foco de audio: al empezar un video, la música se pausa sola.
 */
@OptIn(UnstableApi::class)
@Singleton
class VideoPlayerHolder @Inject constructor(@ApplicationContext context: Context, streamHeaders: YouTubeStreamHeaders) {

    /**
     * Sin agente fijo en la fábrica: Media3 lo pone DESPUÉS de las cabeceras de cada petición y pisaba el que exige
     * cada URL de YouTube. El propio va como cabecera por defecto y lo reemplaza el de cada URL.
     */
    val http: DataSource.Factory = YouTubeRequestDataSource.Factory(
        DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(mapOf(USER_AGENT_HEADER to USER_AGENT)),
        streamHeaders,
    )

    /** Imagen, sonido y subtítulos por trozos: así YouTube no frena la descarga (ver [ChunkedDataSource]). */
    internal val chunked = ChunkedDataSource.Factory(http, CHUNK_BYTES)

    val player: ExoPlayer by lazy {
        ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Arranca con 1 s listo (no 2.5 s): se ve antes; si se corta, espera un poco más para no cortarse otra vez.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(MIN_BUFFER_MS, MAX_BUFFER_MS, START_BUFFER_MS, RESUME_BUFFER_MS)
                    .build(),
            )
            .setSeekBackIncrementMs(SEEK_STEP_MS)
            .setSeekForwardIncrementMs(SEEK_STEP_MS)
            .build()
            .apply {
                // Videos en vivo (HLS): una sola calidad, sin cambiar a mitad de camino. Algunos decodificadores (el del
                // emulador, varios de gama media) muestran la imagen rota al cambiar de resolución en plena reproducción.
                trackSelectionParameters = trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(true).build()
            }
    }

    /** Solo audio (pantalla apagada): no se decodifica ni se descarga más imagen de la necesaria. */
    fun setVideoEnabled(enabled: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled)
            .build()
    }

    companion object {
        const val SEEK_STEP_MS = 10_000L
        private const val USER_AGENT = "Sonora/0.1 (Android; ExoPlayer)"
        private const val USER_AGENT_HEADER = "User-Agent"

        /** 4 MB: YouTube entrega rápido hasta ~10 MB por pedido; más grande, lo frena. */
        private const val CHUNK_BYTES = 4L * 1024 * 1024
        private const val MIN_BUFFER_MS = 30_000
        private const val MAX_BUFFER_MS = 60_000
        private const val START_BUFFER_MS = 1_000
        private const val RESUME_BUFFER_MS = 3_000
    }
}
