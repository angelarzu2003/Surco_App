package dev.angel.sonora.engine.playback

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import dev.angel.sonora.core.domain.config.PlaybackConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.PlaybackHistoryRepository
import dev.angel.sonora.engine.playback.route.AudioOutputs
import kotlinx.coroutines.Dispatchers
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
    private val now: () -> Long = System::currentTimeMillis,
    /** Después de guardar: el recomendador premia o castiga lo que recomendó. */
    private val onRecorded: suspend (PlayEvent) -> Unit = {},
) : Player.Listener {

    private val audioManager = context.getSystemService(AudioManager::class.java)

    /**
     * Scope propio sin cancelar: el último evento se guarda aunque el servicio se esté cerrando. Un error al guardar
     * se anota y se pierde ese evento: nunca debe cerrar la app (ni cortar la música) por una estadística.
     */
    private val writeScope = backgroundScope(Dispatchers.IO, ErrorCode.DATA_HISTORY)

    private var current: Listening? = null
    private var nextTransitionCompletes = false

    /** El crossfade salta a la siguiente con un "seek", pero para el recomendador es una escucha completa. */
    fun markNextTransitionAsCompleted() {
        nextTransitionCompletes = true
    }

    private inner class Listening(val trackId: TrackId, val durationMs: Long, val origin: PlayOrigin) {
        /** Cuando empezó a sonar, no cuando se puso: la cola de ayer vuelve en pausa y puede tardar horas en sonar. */
        var startedAtMs: Long = 0
            private set
        private var accumulatedMs = 0L
        private var playingSince: Long? = null

        fun resume() {
            if (startedAtMs == 0L) startedAtMs = now()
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
        // Terminó la cola y se le dio ▶ otra vez: es una escucha nueva de la misma canción, sin cambio de canción que avise.
        if (isPlaying && current == null) start(player.currentMediaItem)
        val listening = current ?: return
        if (isPlaying) listening.resume() else listening.pause()
    }

    /**
     * La última de la cola se terminó y no hay a cuál pasar. Sin esto quedaba abierta hasta poner otra cosa y se guardaba
     * como saltada: el recomendador bajaba justo la que se escuchó completa.
     */
    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && player.mediaItemCount > 0) finish(PlayEndReason.COMPLETED)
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
}
