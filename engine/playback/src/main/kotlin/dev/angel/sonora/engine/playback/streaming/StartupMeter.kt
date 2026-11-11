package dev.angel.sonora.engine.playback.streaming

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.StartupLog

/**
 * Cuenta el tiempo entre que se pide una canción en línea y que suena. Aparte del reproductor para poder probarlo con un
 * reloj falso: solo recuerda UNA canción pendiente (la última pedida), porque pedir otra descarta la anterior.
 */
internal class StartupTimer(private val now: () -> Long = { System.nanoTime() / NANOS_PER_MS }) {
    private var key: Pair<TrackSource, String>? = null
    private var since = 0L

    fun requested(key: Pair<TrackSource, String>) {
        this.key = key
        since = now()
    }

    fun cancel() {
        key = null
    }

    /** Los milisegundos desde que se pidió [key]; null si no era la pendiente. Solo cuenta la primera vez. */
    fun playing(key: Pair<TrackSource, String>): Long? {
        if (this.key != key) return null
        this.key = null
        return (now() - since).coerceAtLeast(0)
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}

/**
 * Anota en [StartupLog] cuánto tardó en sonar cada canción en línea que la persona pidió: desde que pasa a ser la actual
 * hasta el primer `isPlaying`. No cuenta las que entran solas al terminar la anterior (ya venían cargadas) ni las que
 * quedan listas en pausa (ahí el tiempo sería el de la persona). Todo es en memoria y no bloquea el hilo principal.
 */
internal class StartupMeter(
    private val player: Player,
    private val log: StartupLog,
    private val timer: StartupTimer = StartupTimer(),
) : Player.Listener {

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val key = mediaItem?.remoteKey()
        val requested = reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
        if (key != null && requested) timer.requested(key) else timer.cancel()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY && !player.playWhenReady) timer.cancel()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) return
        val key = player.currentMediaItem?.remoteKey() ?: return
        timer.playing(key)?.let { log.playing(key.first, key.second, it) }
    }

    override fun onPlayerError(error: PlaybackException) = timer.cancel()
}
