package dev.angel.sonora.engine.playback.silence

/**
 * "Saltar silencios": qué hacer con cada trozo de audio ya decodificado. Se quita el silencio de antes de la primera nota y
 * el de después de la última; el de en medio de la canción se respeta.
 *
 * Al llegar un silencio no se sabe si la canción terminó o solo hizo una pausa: pasa el primer medio segundo (para no cortar
 * el final en seco) y el resto se aparta. Si la música vuelve, se repone tal cual; si no, nunca suena.
 */
internal class SilenceTrimmer {
    enum class Verdict {
        /** Suena. */
        PLAY,

        /** No suena, por ahora ([heldFrames]) o del todo. */
        DROP,

        /** Era una pausa de la canción: antes de este trozo van los [heldFrames] cuadros de silencio que se apartaron. */
        RESTORE,

        /** Lo de antes se quitó del todo: la canción salta hasta este trozo. */
        JUMP,
    }

    /** Lo apartado hasta ahora; sigue disponible tras un [Verdict.RESTORE] hasta el siguiente trozo. */
    var heldFrames = 0L
        private set

    private var started = false
    private var leading = false
    private var playedFrames = 0L
    private var quietFrames = 0L
    private var dropped = false
    private var restored = false

    /** Otra canción, o se movió la barra: lo apartado ya no vuelve. */
    fun reset() {
        heldFrames = 0
        started = false
        leading = false
        playedFrames = 0
        quietFrames = 0
        dropped = false
        restored = false
    }

    /**
     * [delayFrames]: los cuadros vacíos que el formato agrega al principio (MP3, AAC, Opus). El reproductor los descuenta de lo
     * primero que recibe: sin dárselos, descontaría la primera nota.
     */
    fun onBuffer(songTimeUs: Long, frames: Int, sampleRate: Int, silent: Boolean, delayFrames: Int = 0): Verdict {
        if (!started) {
            started = true
            leading = songTimeUs <= NEAR_START_US
        }
        if (restored) {
            restored = false
            heldFrames = 0
        }
        val verdict = if (silent) onSilence(frames, sampleRate, delayFrames) else onSound(sampleRate)
        if (verdict != Verdict.DROP) playedFrames += frames
        return verdict
    }

    private fun onSilence(frames: Int, sampleRate: Int, delayFrames: Int): Verdict {
        val plays = if (leading) playedFrames < delayFrames else quietFrames < sampleRate * KEPT_MS / MS_PER_SECOND
        when {
            leading -> dropped = !plays
            plays -> quietFrames += frames
            else -> heldFrames += frames
        }
        return if (plays) Verdict.PLAY else Verdict.DROP
    }

    private fun onSound(sampleRate: Int): Verdict {
        val jump = dropped || heldFrames > sampleRate * MAX_PAUSE_S
        leading = false
        dropped = false
        quietFrames = 0
        if (jump) heldFrames = 0
        restored = heldFrames > 0
        return when {
            jump -> Verdict.JUMP
            restored -> Verdict.RESTORE
            else -> Verdict.PLAY
        }
    }

    private companion object {
        /** Empezar a media canción (barra, Automix) no es el principio: ahí no se quita nada de entrada. */
        const val NEAR_START_US = 200_000L

        const val KEPT_MS = 500L
        const val MS_PER_SECOND = 1_000L

        /** Más que esto no es una pausa: es lo que separa una pista escondida del final de la canción. */
        const val MAX_PAUSE_S = 10L
    }
}
