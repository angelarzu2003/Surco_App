package dev.angel.sonora.engine.playback.cast

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ForwardingTimeline
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * El reproductor que ve la app mientras se transmite: la cola sigue siendo la del reproductor del teléfono (que se
 * detiene para no bajar audio de más), y reproducir, pausar, adelantar y el volumen se mandan al aparato. Al terminar
 * una canción allá se pasa a la siguiente de la cola, con repetir y aleatorio como siempre; la siguiente se prepara
 * mientras suena la actual para que el cambio sea rápido.
 */
@OptIn(UnstableApi::class)
internal class CastPlayer(
    private val local: Player,
    private val renderer: CastRenderer,
    /** Publica la canción en el servidor del teléfono (dirección y datos para la pantalla); `true` si es por adelantado. */
    private val publish: suspend (MediaItem, Boolean) -> Pair<String, String>,
    private val scope: CoroutineScope,
    /** Texto para la notificación y la pantalla de bloqueo ("en Xbox de la sala"). */
    private val deviceLabel: String,
    /** Justo antes de pasar sola a la siguiente: esa canción se escuchó completa (para el recomendador). */
    private val onCompleted: () -> Unit,
    /** Temporizador "al terminar la canción": no pasar a la siguiente. */
    private val stopsAfterTrack: () -> Boolean,
    private val onStoppedAfterTrack: () -> Unit,
    /** El aparato dejó de responder o no pudo con varias canciones seguidas. */
    private val onLost: () -> Unit,
    /** Para el registro de diagnóstico: qué hizo el aparato (nunca el nombre de la canción). */
    private val log: (String) -> Unit = {},
) : ForwardingSimpleBasePlayer(local) {

    /** Si la canción ya terminó en el aparato, aunque no diga bien la posición. */
    private val trackEnd = TrackEnd { SystemClock.elapsedRealtime() }

    private val pauseGuard = PauseGuard()

    /** Terminó la canción y el temporizador la detuvo ahí: ▶ sigue con la siguiente. */
    private var heldAtEnd = false

    /** El último "detente" al aparato, para no mandarle otra cosa antes de que lo procese. */
    var stopping: Job? = null
        private set

    private var wantPlay = local.playWhenReady
    private var loading = true
    private var ended = false
    private var remotePlaying = false
    private var positionMs = 0L
    private var remoteDurationMs = 0L
    private var lastCommandAt = 0L
    private var sawPlaying = false
    private var failuresInRow = 0

    /** Último estado que dijo el aparato, para anotar solo los cambios en el registro. */
    private var lastTransport = ""
    private var pollFailures = 0
    private var polls = 0
    private var castJob: Job? = null
    private var pollJob: Job? = null
    private var stamp = SystemClock.elapsedRealtime()
    private var pendingStart = 0L

    /** La canción de la cola que está en el aparato. */
    private var castingId: String? = null

    /** Volumen del aparato (0-100); -1 mientras no se sabe o si no deja cambiarlo. */
    private var volume = -1
    private var lastVolumeAt = 0L

    /** La siguiente de la cola ya publicada (id de la cola → dirección y datos). */
    private var prepared: Pair<String, Deferred<Pair<String, String>>>? = null

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // La cola se reacomodó (la radio agregó canciones) pero sigue la misma: no se vuelve a mandar.
            if (mediaItem?.mediaId != null && mediaItem.mediaId == castingId) return
            castCurrent(0)
        }
    }

    fun start() {
        val from = local.currentPosition
        local.addListener(listener)
        // El teléfono no reproduce ni baja audio mientras tanto; la cola y la canción actual se quedan.
        local.stop()
        castCurrent(from)
        if (renderer.hasVolume) scope.launch { readVolume() }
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
        prepared?.second?.cancel()
        prepared = null
        stopping = scope.launch(Dispatchers.IO + NonCancellable) { quietly { renderer.stop() } }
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
        val builder = base.buildUpon()
            .setPlaylist(
                CastTimeline(base.timeline, base.currentMediaItemIndex, remoteDurationMs),
                base.currentTracks,
                onDevice(base.currentMetadata),
            )
            .setAvailableCommands(base.availableCommands.buildUpon().addAll(*CAST_COMMANDS).build())
            .setPlayWhenReady(wantPlay, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(playbackState)
            .setPlaybackSuppressionReason(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            .setPlayerError(null)
            .setIsLoading(loading)
            .setContentPositionMs(supplier)
        if (volume >= 0) {
            // Volumen remoto: los botones del teléfono mueven el de la Xbox (Media3 se lo dice al sistema).
            builder.setDeviceInfo(DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(MAX_VOLUME).build())
                .setDeviceVolume(volume)
                .setIsDeviceMuted(false)
        }
        return builder.build()
    }

    /** Notificación y pantalla de bloqueo: "Kendrick Lamar · en Xbox de la sala". */
    private fun onDevice(metadata: MediaMetadata): MediaMetadata {
        val artist = listOfNotNull(metadata.artist?.toString()?.ifBlank { null }, deviceLabel).joinToString(" · ")
        return metadata.buildUpon().setArtist(artist).build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        positionMs = estimate()
        stamp = SystemClock.elapsedRealtime()
        wantPlay = playWhenReady
        lastCommandAt = stamp
        pauseGuard.asked(playWhenReady)
        if (heldAtEnd && playWhenReady) {
            heldAtEnd = false
            advance()
        } else if (ended && playWhenReady) {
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
            trackEnd.seeked(target)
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

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> = setVolume(deviceVolume)

    override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> = setVolume(volume + VOLUME_STEP)

    override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> = setVolume(volume - VOLUME_STEP)

    override fun handleSetDeviceMuted(muted: Boolean, flags: Int): ListenableFuture<*> = setVolume(if (muted) 0 else VOLUME_STEP)

    private fun setVolume(target: Int): ListenableFuture<*> {
        if (volume < 0) return Futures.immediateVoidFuture()
        volume = target.coerceIn(0, MAX_VOLUME)
        lastVolumeAt = SystemClock.elapsedRealtime()
        val value = volume
        scope.launch(Dispatchers.IO) { quietly { renderer.setVolume(value) } }
        return Futures.immediateVoidFuture()
    }

    private suspend fun readVolume() {
        val read = withContext(Dispatchers.IO) {
            try {
                renderer.volume()
            } catch (_: IOException) {
                null
            }
        } ?: return
        // Si se acaba de mover con los botones, manda lo del teléfono (la Xbox aún no lo reflejaba).
        if (SystemClock.elapsedRealtime() - lastVolumeAt < SETTLE_MS || read == volume) return
        volume = read
        invalidateState()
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
        heldAtEnd = false
        remotePlaying = false
        sawPlaying = false
        remoteDurationMs = 0
        positionMs = from
        trackEnd.reset(from)
        stamp = SystemClock.elapsedRealtime()
        castingId = item.mediaId
        // Lo preparado se suelta solo cuando ya se usó: si este intento se interrumpe, el siguiente lo aprovecha.
        val ready = prepared?.takeIf { it.first == item.mediaId }?.second
        if (ready == null) {
            prepared?.second?.cancel()
            prepared = null
        }
        invalidateState()
        castJob = scope.launch {
            try {
                val play = wantPlay
                val (url, metadata) = readyOrPublish(ready, item)
                withContext(Dispatchers.IO) {
                    // Algunos aparatos no aceptan otra canción mientras suena la anterior.
                    quietly { renderer.stop() }
                    sendUri(url, metadata)
                    // Un Play o un adelantar rechazados mientras el aparato todavía carga no hacen fallar la canción:
                    // antes, dos rechazos de Play saltaban a la siguiente y tres desconectaban (Xbox, 17/12).
                    if (play) startWhenLoaded()
                    if (from > MIN_RESUME_MS) quietly { seekWhenReady(from) }
                }
                if (prepared?.second === ready) prepared = null
                failuresInRow = 0
            } catch (e: CancellationException) {
                throw e
            } catch (
                // El aparato rechazó la canción (formato) o el teléfono no pudo prepararla.
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.CAST_SEND, e)
                val why = "${e.javaClass.simpleName}: ${e.message.orEmpty().take(MAX_ERROR)}"
                log("no se pudo mandar la canción (${failuresInRow + 1}.ª seguida): $why")
                failuresInRow++
                if (failuresInRow < MAX_FAILURES_IN_ROW && local.hasNextMediaItem()) local.seekToNextMediaItem() else onLost()
            }
        }
    }

    /** Lo preparado por adelantado si salió bien; si no, se publica ahora. */
    private suspend fun readyOrPublish(ready: Deferred<Pair<String, String>>?, item: MediaItem): Pair<String, String> {
        val early = try {
            ready?.await()
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            null
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.CAST_FILES, e)
            null
        }
        return early ?: withContext(Dispatchers.IO) { publish(item, false) }
    }

    /**
     * Manda la canción. Si el aparato la rechaza (la Xbox contesta error si todavía está cambiando de canción), se
     * detiene, se espera un poco y se manda otra vez.
     */
    private suspend fun sendUri(url: String, metadata: String) {
        try {
            renderer.setUri(url, metadata)
        } catch (e: IOException) {
            // No contestó a tiempo, pero quizá ya la tiene: detenerla y mandarla otra vez la cortaba y la reiniciaba.
            val taken = try {
                renderer.currentUri() == url
            } catch (_: IOException) {
                false
            }
            if (taken) {
                log("el aparato tardó en contestar pero ya tiene la canción")
                return
            }
            log("el aparato no tomó la canción a la primera: ${e.message.orEmpty().take(MAX_ERROR)}")
            quietly { renderer.stop() }
            delay(RETRY_MS)
            renderer.setUri(url, metadata)
        }
    }

    /** Mientras suena una, la siguiente de la cola ya se resuelve y se empieza a bajar. */
    private fun prepareNext() {
        val index = local.nextMediaItemIndex
        if (index == C.INDEX_UNSET || prepared != null) return
        val next = local.getMediaItemAt(index)
        prepared = next.mediaId to scope.async(Dispatchers.IO) { publish(next, true) }
    }

    /**
     * La Xbox (app Media Player, "playtoreceiversource") abre la canción unos instantes después de SetAVTransportURI, y
     * un Play que llega antes se pierde: se quedaba en 0:00 con la duración puesta y el botón de reproducir. Se espera
     * a que salga de TRANSITIONING y se insiste con Play hasta que de verdad suene (unos 9 s como mucho).
     */
    private suspend fun startWhenLoaded() {
        quietly { renderer.play() }
        repeat(START_CHECKS) {
            delay(START_CHECK_MS)
            if (!wantPlay) return
            val transport = try {
                renderer.transportState()
            } catch (_: IOException) {
                return@repeat
            }
            when (transport) {
                "PLAYING" -> return
                "TRANSITIONING" -> Unit
                else -> quietly { renderer.play() }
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
            onPollFailed()
            return
        }
        pollFailures = 0
        if (reading.first != lastTransport) {
            lastTransport = reading.first
            val (at, of) = reading.second.positionMs / MS_PER_S to reading.second.durationMs / MS_PER_S
            log("aparato: ${reading.first} en $at de $of s${if (castJob?.isActive == true) " (mandando canción)" else ""}")
        }
        if (renderer.hasVolume && ++polls % VOLUME_EVERY_POLLS == 0) readVolume()
        if (castJob?.isActive == true) return
        apply(reading.first, reading.second)
        invalidateState()
    }

    /** Lo que reporta el aparato: sonando, en pausa, cargando o detenido. */
    private fun apply(transport: String, position: DlnaRenderer.Position) {
        val settled = SystemClock.elapsedRealtime() - lastCommandAt > SETTLE_MS
        if (position.durationMs > 0) remoteDurationMs = position.durationMs
        trackEnd.observe(transport, position.positionMs, duration())
        when (transport) {
            TrackEnd.PLAYING -> {
                if (!sawPlaying) prepareNext()
                sawPlaying = true
                loading = false
                remotePlaying = true
                if (settled) onRemotePlaying()
                update()
                // Pasó del final sin detenerse (la empezó de nuevo sola o se quedó ahí): la siguiente.
                if (settled && trackEnd.overran) {
                    log("el aparato pasó del final sin detenerse: se manda la siguiente")
                    onRemoteStopped(transport)
                }
            }

            TrackEnd.PAUSED -> onRemotePaused(settled)

            "TRANSITIONING" -> loading = true

            // Detenida: terminó la canción, o se cargó y espera a que le den reproducir.
            else -> {
                if (sawPlaying && settled) {
                    onRemoteStopped(transport)
                } else if (!sawPlaying) {
                    loading = false
                }
            }
        }
    }

    private fun duration(): Long = remoteDurationMs.takeIf { it > 0 } ?: local.currentMediaItem?.mediaMetadata?.durationMs ?: 0L

    /** Sigue sonando: o no hizo caso todavía a la pausa (se repite) o se reanudó desde el aparato. */
    private fun onRemotePlaying() {
        if (!wantPlay && pauseGuard.shouldRepeat()) {
            lastCommandAt = SystemClock.elapsedRealtime()
            log("el aparato no hizo caso a la pausa: se repite")
            scope.launch(Dispatchers.IO) { quietly { renderer.pause() } }
        } else {
            wantPlay = true
        }
    }

    /**
     * En pausa en el aparato. Si ya había sonado, se pausó desde el control de la Xbox; si nunca sonó, es que se cargó en
     * pausa (Media Player de la Xbox) y se le vuelve a dar Play.
     */
    private fun onRemotePaused(settled: Boolean) {
        pauseGuard.confirmed()
        loading = false
        remotePlaying = false
        update()
        // Algunos aparatos, al terminar, se quedan en pausa en el final en vez de detenerse.
        if (settled && sawPlaying && trackEnd.atEnd(duration())) {
            onRemoteStopped(TrackEnd.PAUSED)
            return
        }
        if (settled && sawPlaying) wantPlay = false
        if (!sawPlaying && wantPlay && settled) scope.launch(Dispatchers.IO) { quietly { renderer.play() } }
    }

    /** Sin respuesta: se muestra cargando y se espera a que la Wi-Fi vuelva; solo tras ~20 s se da por perdido. */
    private fun onPollFailed() {
        pollFailures++
        if (pollFailures >= MAX_POLL_FAILURES) {
            Faults.note(ErrorCode.CAST_LOST, detail = "$pollFailures preguntas sin respuesta")
            onLost()
            return
        }
        if (pollFailures == SHOW_LOADING_AFTER) {
            positionMs = estimate()
            stamp = SystemClock.elapsedRealtime()
            loading = true
            invalidateState()
        }
    }

    private fun update() {
        positionMs = trackEnd.progressMs
        stamp = SystemClock.elapsedRealtime()
    }

    /** Se detuvo: si fue al final, la siguiente de la cola; si no, se detuvo desde el aparato. */
    private fun onRemoteStopped(transport: String) {
        sawPlaying = false
        remotePlaying = false
        pauseGuard.confirmed()
        val atEnd = trackEnd.atEnd(duration())
        val where = if (atEnd) "al final" else "a mitad"
        log("el aparato quedó en $transport $where (${trackEnd.progressMs / MS_PER_S} de ${duration() / MS_PER_S} s)")
        when {
            !atEnd -> wantPlay = false

            stopsAfterTrack() -> {
                // En la última de la cola no queda nada con qué seguir: es el final normal.
                heldAtEnd = local.hasNextMediaItem() || local.repeatMode == Player.REPEAT_MODE_ONE
                wantPlay = false
                if (!heldAtEnd) ended = true
                scope.launch(Dispatchers.IO) { quietly { renderer.stop() } }
                onStoppedAfterTrack()
            }

            else -> advance()
        }
    }

    /** La canción se escuchó completa: la siguiente, la misma si se repite, o el final de la cola. */
    private fun advance() {
        when {
            local.repeatMode == Player.REPEAT_MODE_ONE -> castCurrent(0)

            local.hasNextMediaItem() -> {
                onCompleted()
                local.seekToNextMediaItem()
            }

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
        const val RETRY_MS = 1_500L
        const val MIN_RESUME_MS = 3_000L

        const val MS_PER_S = 1_000L
        const val SEEK_WAIT_STEPS = 15

        /** Revisiones tras mandar la canción hasta que suene, y cada cuánto. */
        const val START_CHECKS = 12
        const val START_CHECK_MS = 750L
        const val MAX_FAILURES_IN_ROW = 3
        const val MAX_ERROR = 120

        /** ~20 s sin respuesta (la Wi-Fi se cayó, la Xbox se apagó) antes de volver al teléfono. */
        const val MAX_POLL_FAILURES = 20
        const val SHOW_LOADING_AFTER = 3
        const val VOLUME_EVERY_POLLS = 5
        const val MAX_VOLUME = 100
        const val VOLUME_STEP = 4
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
            Player.COMMAND_GET_DEVICE_VOLUME,
            Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
            Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
        )
    }
}
