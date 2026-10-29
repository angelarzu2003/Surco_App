package dev.angel.sonora.core.domain.model

import kotlin.math.abs

/**
 * Orden de la cola para Automix (plan: "Ordena la cola por tonalidad compatible en la rueda Camelot"): desde la
 * canción actual, cada paso elige la que mejor encaja con la anterior por tonalidad, tempo (±8 %, también a doble o
 * mitad) y energía parecida. Las canciones sin análisis van al final en su orden.
 */
object MixOrder {
    private const val TEMPO_TOLERANCE = 0.08f
    private const val KEY_POINTS = 1f
    private const val TEMPO_POINTS = 1f

    /** [upcoming]: (clave en la cola, características). Devuelve las claves en el orden nuevo. */
    fun order(current: TrackFeatures?, upcoming: List<Pair<String, TrackFeatures?>>): List<String> {
        val analyzed = upcoming.filter { it.second != null }.toMutableList()
        val rest = upcoming.filter { it.second == null }.map { it.first }
        val result = ArrayList<String>(upcoming.size)
        var previous = current
        while (analyzed.isNotEmpty()) {
            val from = previous
            val next = if (from == null) analyzed.first() else analyzed.maxBy { score(from, it.second!!) }
            analyzed.remove(next)
            result += next.first
            previous = next.second
        }
        return result + rest
    }

    fun score(from: TrackFeatures, to: TrackFeatures): Float {
        var score = -abs(from.energy - to.energy)
        if (from.camelot.compatibleWith(to.camelot)) score += KEY_POINTS
        if (tempoCompatible(from.bpm, to.bpm)) score += TEMPO_POINTS
        return score
    }

    fun tempoCompatible(a: Float, b: Float): Boolean {
        if (a <= 0f || b <= 0f) return false
        return listOf(b, b * 2f, b / 2f).any { abs(it - a) / a <= TEMPO_TOLERANCE }
    }
}
