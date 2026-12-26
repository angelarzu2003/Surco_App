package dev.angel.sonora.engine.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.config.PlaybackConfig
import dev.angel.sonora.core.domain.model.AppError
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.PlaybackProgress
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.RepeatMode
import dev.angel.sonora.core.domain.model.SleepTimer
import dev.angel.sonora.core.domain.model.StreamFormat
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.playback.SkippedSong
import java.security.SecureRandom
import java.util.concurrent.ExecutionException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

/**
 * Habla con [PlaybackService] a través de un MediaController. Todas las llamadas deben hacerse
 * desde el hilo principal (así lo exige Media3); los ViewModel ya lo hacen.
 */
@Singleton
class MediaControllerPlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val config: PlaybackConfig,
    skippedSongs: SkippedSongs,
) : PlaybackController {

    override val skipped: Flow<SkippedSong> = skippedSongs.all

    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val pending = ArrayDeque<(MediaController) -> Unit>()

    /** Aleatorio propio: se baraja lo que viene después de la canción actual y se puede volver al orden original. */
    private var shuffleEnabled = false

    /** Por entrada ([MediaIds.instance]) y no por canción: la de una entrada puede cambiar por una versión mejor ([LiveQueue]). */
    private var originalOrder: Map<String, Int> = emptyMap()
    private var sleepTimer: SleepTimer? = null
    private val seedSource = SecureRandom()
    private var shuffleCount = 0
    private var lastShuffle: List<String> = emptyList()
    private val shuffleMemory = ShuffleMemory(context)
    private var shuffleRestored = false

    private val queueChanges = QueueChanges()

    private val listener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) = queueChanges.onTimelineChanged(timeline, reason)

        // onEvents llega después de los avisos individuales del mismo lote: la bandera ya está puesta si cambió la lista.
        override fun onEvents(player: Player, events: Player.Events) {
            publish(player, rebuildQueue = queueChanges.consume())
        }
    }

    init {
        connect()
    }

    private fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            // El temporizador vive en el servicio; sus cambios llegan como extras de la sesión.
            .setListener(
                object : MediaController.Listener {
                    override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                        sleepTimer = SleepTimerCommands.fromBundle(extras)
                        publish(controller, rebuildQueue = false)
                    }
                },
            )
            .buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    onConnected(future.get())
                } catch (e: ExecutionException) {
                    controllerFuture = null
                    _state.value = _state.value.copy(error = AppError.Unexpected(e.cause?.message))
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    private fun onConnected(connected: MediaController) {
        controller = connected
        sleepTimer = SleepTimerCommands.fromBundle(connected.sessionExtras)
        connected.addListener(listener)
        if (!shuffleRestored) {
            shuffleRestored = true
            shuffleMemory.read()?.let { order ->
                shuffleEnabled = true
                originalOrder = order
            }
        }
        publish(connected, rebuildQueue = true)
        while (pending.isNotEmpty()) pending.removeFirst().invoke(connected)
    }

    private fun withController(action: (MediaController) -> Unit) {
        val current = controller
        if (current != null && current.isConnected) {
            action(current)
        } else {
            pending.addLast(action)
            if (current != null && !current.isConnected) {
                controller = null
                controllerFuture = null
            }
            connect()
        }
    }

    override val progress: Flow<PlaybackProgress> = flow {
        while (currentCoroutineContext().isActive) {
            controller?.let { c ->
                emit(
                    PlaybackProgress(
                        positionMs = c.currentPosition,
                        bufferedMs = c.bufferedPosition,
                        // Sin cargar (la cola que vuelve al abrir, en pausa) el reproductor aún no sabe la duración: la
                        // de la canción guardada, para no ver 0:00 / 0:00 hasta darle ▶.
                        durationMs = c.duration.takeIf { it != C.TIME_UNSET }
                            ?: c.currentMediaItem?.mediaMetadata?.durationMs
                            ?: 0,
                    ),
                )
            }
            delay(config.progressTick)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Main)

    override fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean, origin: PlayOrigin, from: String?) {
        if (tracks.isEmpty()) return
        val items = tracks.map { it.toMediaItem(MediaIds.queueInstance(it.id, origin)) }
        withController { c ->
            // En la sesión (no solo aquí): si la app se cierra y vuelve mientras suena, sigue diciendo de dónde viene.
            c.playlistMetadata = MediaMetadata.Builder().setTitle(from).build()
            shuffleEnabled = shuffle
            originalOrder = items.mapIndexed { i, item -> MediaIds.instance(item.mediaId) to i }.toMap()
            shuffleMemory.save(shuffleEnabled, originalOrder)
            if (shuffle) {
                c.setMediaItems(freshShuffle(items), 0, 0)
            } else {
                c.setMediaItems(items, startIndex.coerceIn(items.indices), 0)
            }
            c.prepare()
            c.play()
        }
    }

    override fun playNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        withController { c ->
            if (c.mediaItemCount == 0) {
                play(tracks)
            } else {
                c.addMediaItems(c.currentMediaItemIndex + 1, tracks.map { it.toMediaItem() })
            }
        }
    }

    override fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        withController { c ->
            if (c.mediaItemCount == 0) {
                play(tracks)
            } else {
                c.addMediaItems(tracks.map { it.toMediaItem() })
            }
        }
    }

    override fun appendRecommended(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val items = tracks.map { it.toMediaItem(MediaIds.queueInstance(it.id, PlayOrigin.RECOMMENDATION)) }
        withController { c ->
            if (c.mediaItemCount == 0) {
                play(tracks, origin = PlayOrigin.RECOMMENDATION)
            } else {
                c.addMediaItems(items)
            }
        }
    }

    override fun togglePlayPause() = withController { c ->
        when (PlayButton.of(c.isPlaying, c.playWhenReady, c.playbackState, c.hasNextMediaItem())) {
            PlayButton.PAUSE -> c.pause()

            PlayButton.PREPARE -> {
                c.prepare()
                c.play()
            }

            PlayButton.CONTINUE -> {
                c.seekToNextMediaItem()
                c.play()
            }

            PlayButton.RESTART -> {
                c.seekToDefaultPosition(0)
                c.play()
            }

            PlayButton.PLAY -> c.play()
        }
    }

    override fun skipNext() = withController { it.seekToNext() }

    /** Si ya pasaron unos segundos, reinicia la canción; si no, va a la anterior (comportamiento estándar de Media3). */
    override fun skipPrevious() = withController { it.seekToPrevious() }

    override fun seekTo(positionMs: Long) = withController { it.seekTo(positionMs) }

    override fun toggleShuffle() = withController { c ->
        shuffleEnabled = !shuffleEnabled
        val current = c.currentMediaItemIndex
        val upcoming = (current + 1 until c.mediaItemCount).map { c.getMediaItemAt(it) }
        if (shuffleEnabled) {
            originalOrder = (0 until c.mediaItemCount).associate { MediaIds.instance(c.getMediaItemAt(it).mediaId) to it }
        }
        shuffleMemory.save(shuffleEnabled, originalOrder)
        if (upcoming.size > 1) {
            val reordered = if (shuffleEnabled) {
                freshShuffle(upcoming)
            } else {
                upcoming.sortedBy { originalOrder[MediaIds.instance(it.mediaId)] ?: Int.MAX_VALUE }
            }
            c.replaceMediaItems(current + 1, c.mediaItemCount, reordered)
        }
        publish(c, rebuildQueue = false)
    }

    /**
     * Cada activación usa una semilla nueva (reloj + generador seguro) y evita repetir el último orden
     * barajado y el orden original: apagar y volver a encender siempre da un orden distinto.
     */
    private fun freshShuffle(items: List<MediaItem>): List<MediaItem> {
        if (items.size < 2) return items
        val random = Random(System.nanoTime() xor seedSource.nextLong() xor (++shuffleCount).toLong())
        val ids = items.map { it.mediaId }
        var result = items.shuffled(random)
        var attempts = 0
        while (attempts++ < MAX_SHUFFLE_ATTEMPTS && items.size > 2 && repeatsAnOrder(result, ids)) {
            result = items.shuffled(random)
        }
        lastShuffle = result.map { it.mediaId }
        return result
    }

    /** El orden barajado quedó igual al anterior o al original (con pocas canciones pasa seguido). */
    private fun repeatsAnOrder(result: List<MediaItem>, original: List<String>): Boolean =
        result.map { it.mediaId }.let { it == lastShuffle || it == original }

    override fun cycleRepeatMode() = withController { c ->
        c.repeatMode = when (c.repeatMode.toDomain().next()) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    override fun playQueueItem(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) {
            c.seekToDefaultPosition(index)
            c.play()
        }
    }

    override fun moveQueueItem(from: Int, to: Int) = withController { c ->
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount && from != to) {
            c.moveMediaItem(from, to)
        }
    }

    override fun removeQueueItem(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    override fun setSpeed(speed: Float) = withController { it.setPlaybackSpeed(speed.coerceIn(MIN_SPEED, MAX_SPEED)) }

    override fun setSleepTimer(timer: SleepTimer?) = withController { c ->
        c.sendCustomCommand(SleepTimerCommands.COMMAND, SleepTimerCommands.toBundle(timer))
    }

    private fun publish(player: Player, rebuildQueue: Boolean) {
        val queue = if (rebuildQueue) {
            (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).toQueueItem() }
        } else {
            _state.value.queue
        }
        _state.value = PlaybackState(
            queue = queue,
            queueTitle = player.playlistMetadata.title?.toString()?.takeIf { it.isNotBlank() },
            currentIndex = if (player.mediaItemCount > 0) player.currentMediaItemIndex else -1,
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            shuffleEnabled = shuffleEnabled,
            repeatMode = player.repeatMode.toDomain(),
            format = player.currentTracks.selectedAudioFormat()?.toStreamFormat(),
            error = player.playerError?.toAppError(),
            speed = player.playbackParameters.speed,
            sleepTimer = sleepTimer,
            isLoading = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING,
        )
    }

    private fun Int.toDomain(): RepeatMode = when (this) {
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        else -> RepeatMode.OFF
    }

    private fun Tracks.selectedAudioFormat(): Format? {
        val group = groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return null
        return (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let(group::getTrackFormat)
    }

    @OptIn(UnstableApi::class)
    private fun Format.toStreamFormat() = StreamFormat(
        mimeType = sampleMimeType,
        sampleRateHz = sampleRate.takeIf { it != Format.NO_VALUE },
        bitrateKbps = (if (bitrate != Format.NO_VALUE) bitrate else averageBitrate)
            .takeIf { it != Format.NO_VALUE }
            ?.div(BITS_PER_KILOBIT),
        channelCount = channelCount.takeIf { it != Format.NO_VALUE },
    )

    private fun PlaybackException.toAppError(): AppError = when {
        // Android quitó el permiso de música (pasa al actualizar desde la 1.8): ExoPlayer lo envuelve como error general.
        isPermissionProblem() -> AppError.PermissionDenied

        else -> fromCode()
    }

    private fun PlaybackException.isPermissionProblem(): Boolean = generateSequence<Throwable>(this) { it.cause }.take(MAX_CAUSES).any {
        it is SecurityException ||
            "SecurityException" in it.message.orEmpty()
    }

    private fun PlaybackException.fromCode(): AppError = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> AppError.FileNotFound

        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> AppError.PermissionDenied

        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        -> AppError.UnsupportedFormat

        else -> AppError.Playback(errorCode)
    }

    private companion object {
        const val BITS_PER_KILOBIT = 1000
        const val MAX_CAUSES = 8
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2f
        const val MAX_SHUFFLE_ATTEMPTS = 8
    }
}
