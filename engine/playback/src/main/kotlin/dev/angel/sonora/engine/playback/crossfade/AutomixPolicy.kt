package dev.angel.sonora.engine.playback.crossfade

import dev.angel.sonora.core.domain.model.TrackFeatures
import kotlin.math.abs

/**
 * Cómo mezclar dos canciones en Automix (plan, Fase 5):
 * - empezar en el pulso de salida de la que se va ([TrackFeatures.mixOutMs]),
 * - que la siguiente entre por su primer pulso con sonido ([TrackFeatures.mixInMs], sin el silencio inicial),
 * - con la duración de fundido que sugiere el análisis (16 pulsos),
 * - y con la siguiente a la velocidad que iguala el tempo, si basta con cambiarlo ±8 % (sin cambiar el tono).
 */
data class AutomixPlan(val startAtMs: Long, val incomingStartMs: Long, val fadeMs: Long, val incomingSpeed: Float)

object AutomixPolicy {
    const val MAX_TEMPO_CHANGE = 0.08f

    /** Fundido mínimo: menos se oye como un corte. */
    const val MIN_FADE_MS = 3_000L

    /** Sin análisis de la canción que se va, Automix mezcla igual al final con este fundido. */
    const val FALLBACK_FADE_MS = 6_000L

    /**
     * Plan para pasar de [outgoing] a [incoming]. Si la que se va no tiene puntos de mezcla, fundido simple al final
     * ([fallbackFadeMs]); null si la canción es demasiado corta para mezclar.
     */
    fun plan(
        outgoing: TrackFeatures?,
        incoming: TrackFeatures?,
        outgoingDurationMs: Long,
        fallbackFadeMs: Long = FALLBACK_FADE_MS,
    ): AutomixPlan? {
        val incomingStart = incoming?.mixInMs ?: 0L
        val mixOut = outgoing?.mixOutMs?.takeIf { it in 1 until outgoingDurationMs - MIN_FADE_MS }
        if (mixOut == null) {
            if (fallbackFadeMs <= 0 || outgoingDurationMs < fallbackFadeMs * 2) return null
            return AutomixPlan(outgoingDurationMs - fallbackFadeMs, incomingStart, fallbackFadeMs, 1f)
        }
        val fade = (outgoing.mixFadeMs ?: fallbackFadeMs).coerceIn(MIN_FADE_MS, outgoingDurationMs - mixOut)
        return AutomixPlan(mixOut, incomingStart, fade, tempoRatio(outgoing.bpm, incoming?.bpm))
    }

    /**
     * Velocidad para que [incomingBpm] suene a [outgoingBpm]; también contra el doble o la mitad (un tema a 70 BPM
     * encaja con uno a 140). 1 si haría falta cambiarlo más de ±8 %: mejor no deformarlo.
     */
    fun tempoRatio(outgoingBpm: Float?, incomingBpm: Float?): Float {
        val out = outgoingBpm?.takeIf { it > 0f } ?: return 1f
        val inc = incomingBpm?.takeIf { it > 0f } ?: return 1f
        val best = listOf(inc, inc * 2f, inc / 2f).map { out / it }.minBy { abs(it - 1f) }
        return if (abs(best - 1f) <= MAX_TEMPO_CHANGE) best else 1f
    }

    /** Después del fundido, la velocidad vuelve poco a poco a la normal ([progress] de 0 a 1). */
    fun rampSpeed(progress: Float, from: Float, to: Float): Float = from + (to - from) * progress.coerceIn(0f, 1f)
}
