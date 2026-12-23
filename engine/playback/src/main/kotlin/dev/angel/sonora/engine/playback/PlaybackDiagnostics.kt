package dev.angel.sonora.engine.playback

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.ErrorReason
import dev.angel.sonora.core.domain.diagnostics.ExplainedError
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.repository.Diagnostics
import java.io.IOException

/**
 * Lo que pasa en la reproducción, para el registro de diagnóstico: errores (con su código), esperas a cargar de más de
 * [SLOW_BUFFER_MS] y por qué cambió la canción. Nunca qué canción era: solo si es en línea (y de qué fuente) o del
 * teléfono.
 */
internal class PlaybackDiagnostics(
    private val player: Player,
    private val diagnostics: Diagnostics,
    /** Qué plan dio la dirección de esa canción ("NEWPIPE"…), para saber cuál falló; null si no se sabe. */
    private val servedBy: (MediaItem) -> String? = { null },
    /** En qué va la música, para que Android lo guarde si cierra la app (ver ProcessSummary). */
    private val summary: (String) -> Unit = {},
) : Player.Listener {

    private var bufferingSince = 0L

    override fun onPlaybackStateChanged(playbackState: Int) {
        val now = SystemClock.elapsedRealtime()
        when (playbackState) {
            Player.STATE_BUFFERING -> bufferingSince = now

            Player.STATE_READY -> {
                val waited = if (bufferingSince > 0) now - bufferingSince else 0
                if (waited >= VERY_SLOW_MS) {
                    Faults.note(ErrorCode.PLAY_SLOW_START, detail = "${waited / MS_PER_S} s, ${kind(player.currentMediaItem)}")
                }
                if (waited >= SLOW_BUFFER_MS) diagnostics.event(AREA, "cargó tras $waited ms (${kind(player.currentMediaItem)})")
                bufferingSince = 0
            }

            Player.STATE_ENDED -> diagnostics.event(AREA, "terminó la cola")

            else -> Unit
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        val state = when {
            isPlaying -> "sonando"
            player.playWhenReady -> "esperando a cargar"
            else -> "en pausa"
        }
        summary("$state · ${kind(player.currentMediaItem)} · ${player.mediaItemCount} en cola")
    }

    override fun onPlayerError(error: PlaybackException) {
        val plan = player.currentMediaItem?.let(servedBy)?.let { " por $it" }.orEmpty()
        val status = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<InvalidResponseCodeException>().firstOrNull()
        val cause = if (status == null) error.cause ?: error else RejectedAddress(status)
        Faults.note(ErrorCode.PLAY_SONG, cause, "${error.errorCodeName}, ${kind(player.currentMediaItem)}$plan")
    }

    /** El servicio contestó con un número en vez del audio: el porqué sale de ese número. */
    private class RejectedAddress(error: InvalidResponseCodeException) :
        IOException("respondió ${error.responseCode}", error),
        ExplainedError {
        override val reason: ErrorReason = ErrorReason.ofHttp(error.responseCode)
    }

    /**
     * Cada pausa y su motivo. En la prueba de 100 canciones del 19/12 la música se pausó sola dos veces a mitad de
     * canción sin error ni otra app con el audio, y no había forma de saber quién la pausó.
     */
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) return
        val why = when (reason) {
            Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "pedida (pantalla, notificación, audífonos u otra app)"
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "otra app tomó el audio"
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "se desconectó la salida de audio"
            Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> "al terminar la canción"
            Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG -> "suprimida demasiado tiempo"
            Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE -> "desde otro aparato"
            else -> "motivo $reason"
        }
        val at = player.currentPosition / MS_PER_S
        diagnostics.event(AREA, "pausa: $why (${kind(player.currentMediaItem)}, a los $at s, estado ${player.playbackState})")
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val why = when (reason) {
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> "siguiente sola"
            Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> "elegida o saltada"
            Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> "cola nueva"
            Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> "repetir"
            else -> "otro"
        }
        diagnostics.event(AREA, "canción: $why (${kind(mediaItem)}, ${player.mediaItemCount} en cola)")
    }

    /** "youtube", "audius", "teléfono"…: de dónde viene, sin decir cuál es. */
    private fun kind(item: MediaItem?): String {
        val uri = (item?.localConfiguration?.uri ?: item?.requestMetadata?.mediaUri)?.toString() ?: return "sin canción"
        return RemoteTrack.parseUri(uri)?.first?.key ?: "teléfono"
    }

    private companion object {
        const val AREA = "reproducción"
        const val SLOW_BUFFER_MS = 2_000L

        /** Más que esto ya no es la red del momento: se cuenta como fallo aunque al final suene. */
        const val VERY_SLOW_MS = 5_000L
        const val MS_PER_S = 1_000L
    }
}
