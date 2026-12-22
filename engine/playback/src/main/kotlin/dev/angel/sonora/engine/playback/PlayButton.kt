package dev.angel.sonora.engine.playback

import androidx.media3.common.Player

/** Lo que hace el botón de reproducir según cómo está el reproductor (sin Android, para poder probarlo). */
internal enum class PlayButton {
    PAUSE,

    /** Detenido (recién abierta la app, o tras un error): hay que prepararlo otra vez. */
    PREPARE,

    /** Terminó la cola y después se agregaron canciones: sigue con ellas. */
    CONTINUE,

    /** Terminó la cola: desde la primera. */
    RESTART,
    PLAY,
    ;

    companion object {
        fun of(isPlaying: Boolean, playWhenReady: Boolean, state: Int, hasNext: Boolean): PlayButton = when {
            // Mientras carga no "suena" todavía: antes volvía a dar ▶ y no se podía pausar.
            isPlaying || (playWhenReady && state == Player.STATE_BUFFERING) -> PAUSE

            state == Player.STATE_IDLE -> PREPARE

            state == Player.STATE_ENDED -> if (hasNext) CONTINUE else RESTART

            else -> PLAY
        }
    }
}
