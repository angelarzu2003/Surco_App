package dev.angel.sonora.engine.playback

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dev.angel.sonora.core.domain.model.SleepTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Temporizador de apagado (plan v1). Vive en el servicio, así sigue corriendo aunque se cierre la app.
 * A la hora fija baja el volumen unos segundos antes de pausar; "al terminar la canción" usa la pausa al final
 * de la pista de ExoPlayer. Al transmitir, lo que se pausa es lo que suena en el aparato ([output]).
 */
@OptIn(UnstableApi::class)
internal class SleepTimerController(
    private val player: ExoPlayer,
    /** Lo que suena de verdad: [player] o, al transmitir, el del aparato. */
    private val output: () -> Player,
    /** Hay un fundido entre canciones: el volumen lo lleva el fundido (que ya cuenta [gain]). */
    private val mixing: () -> Boolean,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val onChanged: (SleepTimer?) -> Unit,
) : Player.Listener {

    private var job: Job? = null
    var current: SleepTimer? = null
        private set

    /** 1 siempre, menos mientras el temporizador baja el volumen. */
    var gain: Float = 1f
        private set

    /** "Al terminar la canción": la actual termina de verdad, sin mezclarla con la siguiente. */
    val stopsAfterTrack: Boolean get() = current == SleepTimer.EndOfTrack

    /** No empezar un fundido: la música está por detenerse. */
    val holdsTransitions: Boolean get() = stopsAfterTrack || gain < 1f

    /** Al transmitir, el aparato terminó la canción y ahí se quedó. */
    fun onTrackEnded() {
        if (stopsAfterTrack) set(null)
    }

    fun start() = player.addListener(this)

    fun release() {
        player.removeListener(this)
        job?.cancel()
    }

    fun set(timer: SleepTimer?) {
        job?.cancel()
        job = null
        player.pauseAtEndOfMediaItems = timer == SleepTimer.EndOfTrack
        current = timer
        if (timer is SleepTimer.At) schedule(timer)
        onChanged(timer)
    }

    private fun schedule(timer: SleepTimer.At) {
        job = scope.launch {
            delay((timer.endsAtMs - now() - FADE_MS).coerceAtLeast(0))
            fadeOutAndPause()
            set(null)
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) {
            catchUp()
        } else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && current == SleepTimer.EndOfTrack) {
            set(null)
        }
    }

    /**
     * Con la música en pausa el teléfono se duerme y la espera se detiene con él: al volver a sonar se ajusta a la hora de
     * verdad y, si ya pasó, el temporizador se quita. Antes se apagaba la música cuando ya nadie se acordaba de él, a
     * veces al otro día.
     */
    private fun catchUp() {
        val timer = current as? SleepTimer.At ?: return
        if (gain < 1f) return
        job?.cancel()
        if (now() >= timer.endsAtMs) set(null) else schedule(timer)
    }

    private suspend fun fadeOutAndPause() {
        if (output() !== player) {
            // En la Xbox o la TV no se baja el volumen: es el del aparato.
            delay(FADE_MS)
            output().pause()
            return
        }
        try {
            for (step in FADE_STEPS downTo 0) {
                volume(step.toFloat() / FADE_STEPS)
                delay(FADE_MS / FADE_STEPS)
            }
            output().pause()
        } finally {
            // También si se cancela o se cambia el temporizador a medio bajar: antes el volumen se quedaba bajo.
            volume(1f)
        }
    }

    private fun volume(value: Float) {
        gain = value
        if (!mixing()) player.volume = value
    }

    private companion object {
        const val FADE_MS = 8_000L
        const val FADE_STEPS = 40
    }
}
