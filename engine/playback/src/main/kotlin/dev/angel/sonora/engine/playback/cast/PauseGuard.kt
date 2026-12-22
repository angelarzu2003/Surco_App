package dev.angel.sonora.engine.playback.cast

/**
 * Una pausa pedida desde el teléfono que el aparato tarda en aceptar. Mientras tanto sigue diciendo "sonando" y eso se
 * tomaba como que se reanudó desde el control de la Xbox: la pausa se deshacía sola. Ahora se le repite unas veces.
 */
internal class PauseGuard {
    private var waiting = false
    private var retries = 0

    /** Se pidió reproducir o pausar desde el teléfono. */
    fun asked(play: Boolean) {
        waiting = !play
        retries = 0
    }

    /** El aparato ya se detuvo: si después suena, es que se reanudó desde allá. */
    fun confirmed() {
        waiting = false
    }

    /** El aparato sigue sonando: true = todavía no hizo caso, hay que repetirle la pausa. */
    fun shouldRepeat(): Boolean {
        if (waiting && retries < MAX_RETRIES) {
            retries++
            return true
        }
        waiting = false
        return false
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}
