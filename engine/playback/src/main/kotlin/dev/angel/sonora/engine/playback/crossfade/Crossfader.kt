package dev.angel.sonora.engine.playback.crossfade

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Crossfade sobre un único ExoPlayer (el de la sesión): al llegar al final, el resto de la canción
 * actual pasa a un reproductor auxiliar que baja de volumen, mientras el principal salta a la
 * siguiente y sube. Así la sesión, la notificación y la cola siguen viendo un solo reproductor.
 *
 * Con Automix, el momento, el punto de entrada y la duración salen del análisis ([AutomixPlan]) y la siguiente
 * entra con el tempo igualado; al terminar el fundido vuelve de a poco a su velocidad.
 */
@OptIn(UnstableApi::class)
internal class Crossfader(
    private val context: Context,
    private val player: ExoPlayer,
    /** La misma fuente que el principal, para que el auxiliar también reproduzca canciones en línea. */
    private val mediaSourceFactory: MediaSource.Factory,
    private val scope: CoroutineScope,
    /** Avisa que el próximo cambio de canción viene del fundido (cuenta como escucha completa). */
    private val onCrossfadeTransition: () -> Unit,
) : Player.Listener {

    var crossfadeMs: Long = 0
        set(value) {
            field = value
            wake()
        }
    var automix: Boolean = false
        set(value) {
            field = value
            wake()
        }

    /** El temporizador de apagado está por detener la música: no se mezcla con la siguiente. */
    var blocked: () -> Boolean = { false }

    /** Volumen general (baja con el temporizador de apagado); el fundido se aplica encima. */
    var gain: () -> Float = { 1f }

    val isMixing: Boolean get() = fade?.isActive == true

    /** Algo cambió (salto, pausa, cola, ajustes): se vuelve a mirar cuándo toca mezclar. */
    private val wakeUps = Channel<Unit>(Channel.CONFLATED)

    /** Calcula el plan de Automix para (actual, siguiente); lo pone el servicio. */
    var planner: suspend (current: MediaItem, next: MediaItem, durationMs: Long) -> AutomixPlan? = { _, _, _ -> null }

    private var tail: ExoPlayer? = null
    private var monitor: Job? = null
    private var fade: Job? = null
    private var ramp: Job? = null
    private var rampTarget: Float? = null
    private var ownTransitionPending = false
    private var plan: AutomixPlan? = null
    private var planKey: Pair<String, String>? = null
    private var planning: Job? = null

    fun start() {
        player.addListener(this)
        monitor = scope.launch {
            while (isActive) {
                if (automix) refreshPlan()
                if (!isMixing && shouldStart()) begin()
                val wait = nextCheckMs()
                if (wait == null) wakeUps.receive() else withTimeoutOrNull(wait) { wakeUps.receive() }
            }
        }
    }

    fun release() {
        monitor?.cancel()
        planning?.cancel()
        finishFade()
        restoreSpeed()
        player.removeListener(this)
        tail?.release()
        tail = null
    }

    fun wake() {
        wakeUps.trySend(Unit)
    }

    /** Cuánto esperar para volver a mirar; null: hasta que algo cambie (en pausa, sin fundido o sin siguiente). */
    private fun nextCheckMs(): Long? {
        if (blocked()) return null
        val hasNext = player.hasNextMediaItem()
        val repeatOne = player.repeatMode == Player.REPEAT_MODE_ONE
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
        val startAt = plan.takeIf { automix && hasNext && !repeatOne }?.startAtMs
            ?: CrossfadePolicy.startAt(crossfadeMs, duration, hasNext, repeatOne)
        return CrossfadePolicy.nextCheckMs(startAt, player.currentPosition, player.playbackParameters.speed, player.isPlaying)
    }

    /** Recalcula el plan cuando cambia la canción actual o la siguiente (la cola se puede reordenar). */
    private fun refreshPlan() {
        val current = player.currentMediaItem ?: return
        val next = if (player.hasNextMediaItem()) player.getMediaItemAt(player.nextMediaItemIndex) else null
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: return
        val key = current.mediaId to next?.mediaId.orEmpty()
        if (key == planKey) return
        planKey = key
        plan = null
        planning?.cancel()
        if (next == null) return
        planning = scope.launch {
            plan = planner(current, next, duration)
            wake()
        }
    }

    private fun shouldStart(): Boolean {
        if (blocked()) return false
        val automixPlan = plan.takeIf { automix }
        if (automixPlan != null) {
            val nextSongComes = player.hasNextMediaItem() && player.repeatMode != Player.REPEAT_MODE_ONE
            return player.isPlaying && nextSongComes && player.currentPosition >= automixPlan.startAtMs
        }
        return CrossfadePolicy.shouldStart(
            crossfadeMs = crossfadeMs,
            isPlaying = player.isPlaying,
            durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0,
            positionMs = player.currentPosition,
            hasNext = player.hasNextMediaItem(),
            repeatOne = player.repeatMode == Player.REPEAT_MODE_ONE,
        )
    }

    private fun begin() {
        val item: MediaItem = player.currentMediaItem ?: return
        val position = player.currentPosition
        val remaining = (player.duration - position).coerceAtLeast(1)
        val automixPlan = plan.takeIf { automix }
        val fadeMs = automixPlan?.fadeMs?.coerceIn(1, remaining) ?: remaining.coerceAtMost(crossfadeMs)
        val baseSpeed = player.playbackParameters.speed

        val tailPlayer = tail ?: ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                // El foco de audio lo maneja el reproductor principal.
                /* handleAudioFocus = */
                false,
            )
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .also { tail = it }
        // Misma sesión de audio que el principal: el ecualizador y la normalización también suenan en la cola del fundido.
        tailPlayer.audioSessionId = player.audioSessionId
        tailPlayer.setMediaItem(item, position)
        tailPlayer.volume = 1f
        tailPlayer.playbackParameters = PlaybackParameters(baseSpeed)
        tailPlayer.prepare()
        tailPlayer.play()

        ownTransitionPending = true
        onCrossfadeTransition()
        player.volume = 0f
        if (automixPlan != null) {
            Log.i(
                TAG,
                "Automix en $position ms: entra en ${automixPlan.incomingStartMs} ms, fundido $fadeMs ms, " +
                    "velocidad ${automixPlan.incomingSpeed}",
            )
            // Entra por su primer pulso y al tempo de la que se va (Sonic: cambia la velocidad, no el tono).
            player.seekTo(player.nextMediaItemIndex, automixPlan.incomingStartMs)
            if (automixPlan.incomingSpeed != 1f) player.playbackParameters = PlaybackParameters(baseSpeed * automixPlan.incomingSpeed)
        } else {
            player.seekToNextMediaItem()
        }

        fade = scope.launch {
            val steps = (fadeMs / STEP_MS).coerceAtLeast(1)
            for (step in 1..steps) {
                val progress = step.toFloat() / steps
                player.volume = CrossfadePolicy.fadeIn(progress) * gain()
                tailPlayer.volume = CrossfadePolicy.fadeOut(progress) * gain()
                delay(STEP_MS)
            }
            finishFade()
            if (automixPlan != null && automixPlan.incomingSpeed != 1f) rampBack(baseSpeed * automixPlan.incomingSpeed, baseSpeed)
        }
    }

    /** Vuelve a la velocidad normal en [RAMP_MS], sin que se note el cambio de tempo. */
    private fun rampBack(from: Float, to: Float) {
        ramp?.cancel()
        rampTarget = to
        ramp = scope.launch {
            val steps = (RAMP_MS / STEP_MS).coerceAtLeast(1)
            for (step in 1..steps) {
                player.playbackParameters = PlaybackParameters(AutomixPolicy.rampSpeed(step.toFloat() / steps, from, to))
                delay(STEP_MS)
            }
            rampTarget = null
        }
    }

    /** Si se interrumpe la vuelta a la velocidad normal, se deja la normal de una vez. */
    private fun restoreSpeed() {
        ramp?.cancel()
        ramp = null
        rampTarget?.let { player.playbackParameters = PlaybackParameters(it) }
        rampTarget = null
    }

    /** Termina el fundido de golpe: volumen normal en el principal y el auxiliar detenido. */
    private fun finishFade() {
        fade?.cancel()
        fade = null
        player.volume = gain()
        tail?.run {
            stop()
            clearMediaItems()
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(*WAKE_ON)) wake()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        val tailPlayer = tail ?: return
        if (fade?.isActive != true) return
        if (isPlaying) tailPlayer.play() else tailPlayer.pause()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (ownTransitionPending) {
            ownTransitionPending = false
            return
        }
        // El usuario cambió de canción a mitad del fundido: se corta y se deja todo normal.
        if (fade?.isActive == true) finishFade()
        restoreSpeed()
    }

    private companion object {
        val WAKE_ON = intArrayOf(
            Player.EVENT_TIMELINE_CHANGED,
            Player.EVENT_MEDIA_ITEM_TRANSITION,
            Player.EVENT_PLAYBACK_STATE_CHANGED,
            Player.EVENT_IS_PLAYING_CHANGED,
            Player.EVENT_POSITION_DISCONTINUITY,
            Player.EVENT_REPEAT_MODE_CHANGED,
            Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
            Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
        )
        const val STEP_MS = 50L
        const val TAG = "SonoraAutomix"

        /** Vuelta gradual a la velocidad normal después de igualar el tempo. */
        const val RAMP_MS = 8_000L
    }
}
