package dev.angel.sonora.engine.playback.crossfade

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Reglas del crossfade, sin dependencias de Android para poder probarlas. */
object CrossfadePolicy {

    /**
     * ¿Hay que empezar a mezclar ya? Solo si está sonando, hay siguiente canción, no se repite
     * la misma, y la canción dura al menos el doble del fundido (si no, se oiría casi entera mezclada).
     */
    fun shouldStart(
        crossfadeMs: Long,
        isPlaying: Boolean,
        durationMs: Long,
        positionMs: Long,
        hasNext: Boolean,
        repeatOne: Boolean,
    ): Boolean {
        val active = crossfadeMs > 0 && isPlaying
        val nextSongComes = hasNext && !repeatOne
        if (!active || !nextSongComes) return false
        if (durationMs < crossfadeMs * 2) return false
        val remaining = durationMs - positionMs
        return remaining in 1..crossfadeMs
    }

    /** Curva de potencia constante: la suma de energías se mantiene y no hay "hueco" a la mitad. */
    fun fadeIn(progress: Float): Float = sin(progress.coerceIn(0f, 1f) * PI / 2).toFloat()

    fun fadeOut(progress: Float): Float = cos(progress.coerceIn(0f, 1f) * PI / 2).toFloat()
}
