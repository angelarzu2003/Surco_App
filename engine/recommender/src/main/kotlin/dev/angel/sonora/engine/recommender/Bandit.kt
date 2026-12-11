package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RankWeights
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Bandido multibrazo con Thompson sampling: cada brazo es un juego de pesos del ranking y su "premio" es que la
 * canción recomendada no se salte. Se sortea una tasa de cada beta(α, β) y gana la más alta; así se explora más lo
 * que todavía tiene pocos datos y se explota lo que ya funcionó. Los números son constantes de las fórmulas
 * (Marsaglia–Tsang, Box–Muller) y los pesos de cada brazo.
 */
@Suppress("MagicNumber")
internal class Bandit(base: RankWeights, private val random: Random) {

    val arms: Map<String, RankWeights> = linkedMapOf(
        BASE to base,
        // Sigue más el ánimo del momento.
        "session" to RankWeights(longTerm = 0.30f, session = 0.50f, popularity = 0.05f, novelty = 0.15f, ia = 0.25f, mood = 0.40f),
        // Más cosas que no has oído.
        "discovery" to RankWeights(longTerm = 0.35f, session = 0.20f, popularity = 0.10f, novelty = 0.35f, ia = 0.20f, mood = 0.20f),
        // Lo de siempre.
        "familiar" to RankWeights(longTerm = 0.55f, session = 0.25f, popularity = 0.15f, novelty = 0.05f, ia = 0.30f, mood = 0.30f),
    )

    fun choose(params: Map<String, Pair<Float, Float>>): String = arms.keys.maxBy { arm ->
        val (alpha, beta) = params[arm] ?: (1f to 1f)
        sampleBeta(alpha.toDouble(), beta.toDouble())
    }

    fun sampleBeta(alpha: Double, beta: Double): Double {
        val x = sampleGamma(alpha)
        val y = sampleGamma(beta)
        return if (x + y > 0) x / (x + y) else 0.5
    }

    /** Marsaglia–Tsang (k ≥ 1; para k < 1 se usa el truco de potencia de un uniforme). */
    private fun sampleGamma(shape: Double): Double {
        if (shape < 1.0) return sampleGamma(shape + 1.0) * random.nextDouble().coerceAtLeast(EPSILON).let { Math.pow(it, 1.0 / shape) }
        val d = shape - 1.0 / 3.0
        val c = 1.0 / sqrt(9.0 * d)
        while (true) {
            val x = normal()
            val v = (1.0 + c * x).let { it * it * it }
            if (v <= 0) continue
            val u = random.nextDouble().coerceAtLeast(EPSILON)
            if (ln(u) < 0.5 * x * x + d - d * v + d * ln(v)) return d * v
        }
    }

    private fun normal(): Double {
        val u1 = random.nextDouble().coerceAtLeast(EPSILON)
        val u2 = random.nextDouble()
        return sqrt(-2.0 * ln(u1)) * cos(2.0 * Math.PI * u2)
    }

    companion object {
        const val BASE = "base"
        private const val EPSILON = 1e-12
    }
}
