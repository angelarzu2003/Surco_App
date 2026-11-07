package dev.angel.sonora.engine.playback.cast

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ForwardingTimeline
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * El reproductor que ve la app mientras se transmite: la cola sigue siendo la del reproductor del teléfono (que se
 * detiene para no bajar audio de más), y reproducir, pausar y adelantar se mandan al aparato. Al terminar una canción
 * allá se pasa a la siguiente de la cola, con repetir y aleatorio como siempre.
 */
@OptIn(UnstableApi::class)
internal class CastPlayer(
    private val local: Player,
    private val renderer: DlnaRenderer,
    /** Publica la canción en el servidor del teléfono: su dirección y los datos para la pantalla del aparato. */
    private val publish: suspend (MediaItem) -> Pair<String, String>,
    private val scope: CoroutineScope,
    /** El aparato dejó de responder o no pudo con varias canciones seguidas. */
    private val onLost: () -> Unit,
) : ForwardingSimpleBasePlayer(local) {

    private var wantPlay = local.playWhenReady
    private var loading = true
    private var ended = false
    private var remotePlaying = false
    private var positionMs = 0L
    private var remoteDurationMs = 0L
    private var lastCommandAt = 0L
    private var sawPlaying = false
    private var failuresInRow = 0
    private var pollFailures = 0
    private var castJob: Job? = null
    private var pollJob: Job? = null
    private var stamp = SystemClock.elapsedRealtime()
    private var pendingStart = 0L

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = castCurrent(0)
    }

    fun start() {
        val from = local.currentPosition
        local.addListener(listener)
        // El teléfono no reproduce ni baja audio mientras tanto; la cola y la canción actual se quedan.
        local.stop()
        castCurrent(from)
        pollJob = scope.launch {
            while (isActive) {
                delay(POLL_MS)
                poll()
            }
        }
    }

    /** Deja de transmitir; devuelve dónde iba y si estaba sonando, para seguir en el teléfono. */
    fun finish(): Pair<Long, Boolean> {
        local.removeListener(listener)
        castJob?.cancel()
        pollJob?.cancel()
        scope.launch(Dispatchers.IO + NonCancellable) { quietly { renderer.stop() } }
        return estimate() to wantPlay
    }

    override fun getState(): State {
        val base = super.getState()
        val position = estimate()
        val playbackState = when {
            ended -> Player.STATE_ENDED
            loading -> Player.STATE_BUFFERING
            else -> Player.STATE_READY
        }
        val supplier = if (wantPlay && remotePlaying && !loading) {
            PositionSupplier.getExtrapolating(position, 1f)
        } else {
            PositionSupplier.getConstant(position)
        }
        return base.buildUpon()
            .setPlaylist(
                CastTimeline(base.timeline, base.currentMediaItemIndex, remoteDurationMs),
                base.currentTracks,
                base.currentMetadata,
            )
            .setAvailableCommands(base.availableCommands.buildUpon().addAll(*CAST_COMMANDS).build())
            .setPlayWhenReady(wantPlay, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(playbackState)
            .setPlaybackSuppressionReason(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            .setPlayerError(null)
            .setIsLoading(loading)
            .setContentPositionMs(supplier)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        positionMs = estimate()
        stamp = SystemClock.elapsedRealtime()
        wantPlay = playWhenReady
        lastCommandAt = stamp
        if (ended && playWhenReady) {
            ended = false
            castCurrent(0)
        } else {
            scope.launch(Dispatchers.IO) { quietly { if (playWhenReady) renderer.play() else renderer.pause() } }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val target = positionMs.takeIf { it != C.TIME_UNSET } ?: 0L
        if (mediaItemIndex == local.currentMediaItemIndex || mediaItemIndex == C.INDEX_UNSET) {
            this.positionMs = target
            stamp = SystemClock.elapsedRealtime()
            lastCommandAt = stamp
            ended = false
            scope.launch(Dispatchers.IO) { quietly { renderer.seek(target) } }
        } else {
            // Otra canción de la cola: el reproductor del teléfono cambia (sin sonar) y eso la manda al aparato.
            pendingStart = target
            local.seekTo(mediaItemIndex, target)
        }
        return Futures.immediateVoidFuture()
    }

    // Mientras se transmite, el teléfono no prepara nada: lo que suena está en el aparato.
    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        wantPlay = false
        scope.launch(Dispatchers.IO) { quietly { renderer.stop() } }
        return Futures.immediateVoidFuture()
    }

    private fun estimate(): Long {
        val elapsed = if (wantPlay && remotePlaying && !loading) SystemClock.elapsedRealtime() - stamp else 0L
        return positionMs + elapsed
    }

    private fun castCurrent(startMs: Long) {
        castJob?.cancel()
        val item = local.currentMediaItem ?: return
        val from = if (pendingStart > 0) pendingStart else startMs
        pendingStart = 0
        loading = true
        ended = false
        remotePlaying = false
        sawPlaying = false
        remoteDurationMs = 0
        positionMs = from
        stamp = SystemClock.elapsedRealtime()
        invalidateState()
        castJob = scope.launch {
            try {
                val play = wantPlay
                withContext(Dispatchers.IO) {
                    val (url, metadata) = publish(item)
                    // Algunos aparatos no aceptan otra canción mientras suena la anterior.
                    quietly { renderer.stop() }
                    renderer.setUri(url, metadata)
                    if (play) renderer.play()
                    if (from > MIN_RESUME_MS) seekWhenReady(from)
                }
                failuresInRow = 0
            } catch (e: CancellationException) {
                throw e
            } catch (
                // El aparato rechazó la canción (formato) o el teléfono no pudo prepararla.
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                failuresInRow++
                if (failuresInRow < MAX_FAILURES_IN_ROW && local.hasNextMediaItem()) local.seekToNextMediaItem() else onLost()
            }
        }
    }

    private suspend fun seekWhenReady(positionMs: Long) {
        repeat(SEEK_WAIT_STEPS) {
            if (renderer.transportState() == "PLAYING" || renderer.transportState() == "PAUSED_PLAYBACK") {
                renderer.seek(positionMs)
                return
            }
            delay(POLL_MS)
        }
    }

    private suspend fun poll() {
        val reading = withContext(Dispatchers.IO) {
            try {
                renderer.transportState() to renderer.position()
            } catch (_: IOException) {
                null
            }
        }
        if (reading == null) {
            if (++pollFailures >= MAX_POLL_FAILURES) onLost()
            return
        }
        pollFailures = 0
        val (transport, position) = reading
        if (castJob?.isActive == true) return
        val previous = positionMs
        val settled = SystemClock.elapsedRealtime() - lastCommandAt > SETTLE_MS
        when (transport) {
            "PLAYING" -> {
                sawPlaying = true
                loading = false
                remotePlaying = true
                if (settled) wantPlay = true
                update(position)
            }

            "PAUSED_PLAYBACK" -> {
                loading = false
                remotePlaying = false
                // Se pausó desde el control de la Xbox.
                if (settled) wantPlay = false
                update(position)
            }

            "TRANSITIONING" -> loading = true

            // Detenida: terminó la canción, o se cargó y espera a que le den reproducir.
            else -> {
                if (sawPlaying && settled) {
                    onRemoteStopped(previous)
                } else if (!sawPlaying) {
                    loading = false
                }
            }
        }
        invalidateState()
    }

    private fun update(position: DlnaRenderer.Position) {
        positionMs = position.positionMs
        stamp = SystemClock.elapsedRealtime()
        if (position.durationMs > 0) remoteDurationMs = position.durationMs
    }

    /** Se detuvo: si fue al final, la siguiente de la cola; si no, se detuvo desde el aparato. */
    private fun onRemoteStopped(lastPositionMs: Long) {
        sawPlaying = false
        remotePlaying = false
        val duration = remoteDurationMs.takeIf { it > 0 } ?: local.currentMediaItem?.mediaMetadata?.durationMs ?: 0L
        val atEnd = duration <= 0 || lastPositionMs >= duration - END_MARGIN_MS
        when {
            !atEnd -> wantPlay = false

            local.repeatMode == Player.REPEAT_MODE_ONE -> castCurrent(0)

            local.hasNextMediaItem() -> local.seekToNextMediaItem()

            else -> {
                ended = true
                wantPlay = false
            }
        }
    }

    private inline fun quietly(block: () -> Unit) {
        try {
            block()
        } catch (_: IOException) {
            // El sondeo se da cuenta si el aparato ya no responde.
        }
    }

    /** La cola con las duraciones conocidas y todas las canciones se pueden adelantar (el teléfono no las cargó). */
    private class CastTimeline(timeline: Timeline, private val current: Int, private val currentDurationMs: Long) :
        ForwardingTimeline(timeline) {
        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window {
            super.getWindow(windowIndex, window, defaultPositionProjectionUs)
            val known = currentDurationMs.takeIf { windowIndex == current && it > 0 } ?: window.mediaItem.mediaMetadata.durationMs
            if (known != null && known > 0) window.durationUs = known * US_PER_MS
            window.isSeekable = true
            window.isDynamic = false
            window.isPlaceholder = false
            return window
        }
    }

    private companion object {
        const val POLL_MS = 1_000L
        const val SETTLE_MS = 3_000L
        const val MIN_RESUME_MS = 3_000L
        const val END_MARGIN_MS = 4_000L
        const val SEEK_WAIT_STEPS = 15
        const val MAX_FAILURES_IN_ROW = 3
        const val MAX_POLL_FAILURES = 8
        const val US_PER_MS = 1000L
        val CAST_COMMANDS = intArrayOf(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
            Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_STOP,
        )
    }
}
