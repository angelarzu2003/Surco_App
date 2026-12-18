package dev.angel.sonora.engine.playback

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.repository.Diagnostics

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
) : Player.Listener {

    private var bufferingSince = 0L

    override fun onPlaybackStateChanged(playbackState: Int) {
        val now = SystemClock.elapsedRealtime()
        when (playbackState) {
            Player.STATE_BUFFERING -> bufferingSince = now

            Player.STATE_READY -> {
                val waited = if (bufferingSince > 0) now - bufferingSince else 0
                if (waited >= SLOW_BUFFER_MS) diagnostics.event(AREA, "cargó tras $waited ms (${kind(player.currentMediaItem)})")
                bufferingSince = 0
            }

            Player.STATE_ENDED -> diagnostics.event(AREA, "terminó la cola")

            else -> Unit
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        val cause = error.cause?.let { " · ${it.javaClass.simpleName}: ${it.message.orEmpty().take(MAX_MESSAGE)}" }.orEmpty()
        val plan = player.currentMediaItem?.let(servedBy)?.let { " por $it" }.orEmpty()
        diagnostics.event(AREA, "error ${error.errorCodeName} (${kind(player.currentMediaItem)}$plan)$cause")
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
        const val MAX_MESSAGE = 160
    }
}
