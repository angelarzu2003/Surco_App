package dev.angel.sonora.engine.playback

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import dev.angel.sonora.core.domain.config.PlaybackConfig
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.PlaybackHistoryRepository
import dev.angel.sonora.engine.playback.route.AudioOutputs
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Mide cuánto se escuchó cada canción y cómo terminó (completa, saltada, detenida).
 * Son las señales implícitas que usará el recomendador.
 */
internal class PlayEventRecorder(
    private var player: Player,
    context: Context,
    private val history: PlaybackHistoryRepository,
    private val config: PlaybackConfig,
    /** Después de guardar: el recomendador premia o castiga lo que recomendó. */
    private val onRecorded: suspend (PlayEvent) -> Unit = {},
) : Player.Listener {

    private val audioManager = context.getSystemService(AudioManager::class.java)

    /**
     * Scope propio sin cancelar: el último evento se guarda aunque el servicio se esté cerrando. Un error al guardar
     * se anota y se pierde ese evento: nunca debe cerrar la app (ni cortar la música) por una estadística.
     */
    private val writeScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.w(TAG, "No se guardó la escucha: ${e.javaClass.simpleName}")
        },
    )

    private var current: Listening? = null
    private var nextTransitionCompletes = false

    /** El crossfade salta a la siguiente con un "seek", pero para el recomendador es una escucha completa. */
    fun markNextTransitionAsCompleted() {
        nextTransitionCompletes = true
    }

    private class Listening(val trackId: TrackId, val durationMs: Long, val origin: PlayOrigin) {
        val startedAtMs: Long = System.currentTimeMillis()
        private var accumulatedMs = 0L
        private var playingSince: Long? = null

        fun resume() {
            if (playingSince == null) playingSince = SystemClock.elapsedRealtime()
        }

        fun pause() {
            playingSince?.let { accumulatedMs += SystemClock.elapsedRealtime() - it }
            playingSince = null
        }

        fun listenedMs(): Long {
            pause()
            return accumulatedMs
        }
    }

    fun attach() {
        player.addListener(this)
        start(player.currentMediaItem)
    }

    /**
     * Escuchar otro reproductor sin cortar la escucha en curso: al transmitir a la Xbox lo que suena allá cuenta igual
     * (y al volver, de nuevo el del teléfono).
     */
    fun follow(next: Player) {
        if (next === player) return
        player.removeListener(this)
        player = next
        next.addListener(this)
        if (next.isPlaying) current?.resume() else current?.pause()
    }

    fun release() {
        finish(PlayEndReason.STOPPED)
        player.removeListener(this)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        val listening = current ?: return
        if (isPlaying) listening.resume() else listening.pause()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val ended = when {
            nextTransitionCompletes -> PlayEndReason.COMPLETED
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> PlayEndReason.COMPLETED
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> PlayEndReason.COMPLETED
            else -> PlayEndReason.SKIPPED
        }
        nextTransitionCompletes = false
        finish(ended)
        start(mediaItem)
    }

    private fun start(item: MediaItem?) {
        val trackId = item?.mediaId?.let(MediaIds::trackId)
        current = trackId?.let { Listening(it, item.mediaMetadata.durationMs ?: 0, MediaIds.origin(item.mediaId)) }
        if (player.isPlaying) current?.resume()
    }

    private fun finish(reason: PlayEndReason) {
        val listening = current ?: return
        current = null
        val listenedMs = listening.listenedMs()
        if (listenedMs < config.minListenToRecord.inWholeMilliseconds) return
        val event = PlayEvent(
            trackId = listening.trackId,
            startedAtMs = listening.startedAtMs,
            listenedMs = listenedMs,
            durationMs = listening.durationMs,
            endReason = reason,
            origin = listening.origin,
            output = currentOutput(),
        )
        writeScope.launch {
            history.record(event)
            onRecorded(event)
        }
    }

    private fun currentOutput(): AudioOutput =
        AudioOutputs.classifyBest(audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.map { it.type }.orEmpty())

    private companion object {
        const val TAG = "PlayEventRecorder"
    }
}
