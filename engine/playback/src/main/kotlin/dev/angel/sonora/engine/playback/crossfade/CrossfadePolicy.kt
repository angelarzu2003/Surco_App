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

    /**
     * Cuándo volver a mirar si toca mezclar. Antes se miraba cada 200 ms toda la canción (900 veces en 3 minutos, con la
     * pantalla apagada); ahora se espera la mitad de lo que falta para [startAtMs] (en tiempo real, con la velocidad),
     * entre [MIN_CHECK_MS] y [MAX_CHECK_MS]: unas 15 veces por canción. Un salto, pausa o cambio de cola despierta antes.
     * null (en pausa o sin mezcla posible ahora): no hace falta mirar hasta que algo cambie.
     */
    fun nextCheckMs(startAtMs: Long?, positionMs: Long, speed: Float, isPlaying: Boolean): Long? {
        if (startAtMs == null || !isPlaying) return null
        val left = ((startAtMs - positionMs) / speed.coerceAtLeast(MIN_SPEED)).toLong()
        return (left / 2).coerceIn(MIN_CHECK_MS, MAX_CHECK_MS)
    }

    /** Dónde empezaría el fundido normal (sin Automix); null si esta canción no se mezcla. */
    fun startAt(crossfadeMs: Long, durationMs: Long, hasNext: Boolean, repeatOne: Boolean): Long? {
        val fits = crossfadeMs > 0 && durationMs >= crossfadeMs * 2
        return if (fits && hasNext && !repeatOne) durationMs - crossfadeMs else null
    }

    const val MIN_CHECK_MS = 200L
    const val MAX_CHECK_MS = 5_000L
    private const val MIN_SPEED = 0.25f

    /** Curva de potencia constante: la suma de energías se mantiene y no hay "hueco" a la mitad. */
    fun fadeIn(progress: Float): Float = sin(progress.coerceIn(0f, 1f) * PI / 2).toFloat()

    fun fadeOut(progress: Float): Float = cos(progress.coerceIn(0f, 1f) * PI / 2).toFloat()
}
