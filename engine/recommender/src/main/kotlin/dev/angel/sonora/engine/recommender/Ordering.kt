package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.TrackFeatures
import kotlin.math.abs

/** Orden final de una lista: sin el mismo artista muchas veces seguidas y, en radios, transiciones suaves. */
internal object Ordering {

    /**
     * Si un artista aparecería más de [maxInARow] veces seguidas, adelanta la siguiente canción de otro artista.
     * Si no hay otra, se queda como está (mejor repetir que dejar la lista corta).
     */
    fun limitArtistRuns(items: List<Recommendation>, maxInARow: Int): List<Recommendation> {
        val pending = items.toMutableList()
        val result = ArrayList<Recommendation>(items.size)
        while (pending.isNotEmpty()) {
            val run = result.takeLastWhile { it.track.artist.equals(result.last().track.artist, ignoreCase = true) }
            val blocked = result.isNotEmpty() && run.size >= maxInARow
            val index = if (blocked) {
                pending.indexOfFirst { !it.track.artist.equals(result.last().track.artist, ignoreCase = true) }.takeIf { it >= 0 } ?: 0
            } else {
                0
            }
            result += pending.removeAt(index)
        }
        return result
    }

    /** Tempos compatibles para mezclar: dentro de ±[tolerance], también a doble o mitad de tempo. */
    fun bpmCompatible(a: Float, b: Float, tolerance: Float): Boolean {
        if (a <= 0f || b <= 0f) return false
        return listOf(b, b * 2f, b / 2f).any { abs(it - a) / a <= tolerance }
    }

    /**
     * Radio: empieza en la semilla y en cada paso elige, de las que quedan, la más parecida a la anterior con premio
     * si el tempo (±8 %) y la tonalidad (rueda Camelot) encajan. Las que no tienen análisis se intercalan.
     */
    fun smoothTransitions(
        seed: Recommendation,
        items: List<Recommendation>,
        features: Map<Long, TrackFeatures>,
        similarity: (Long, Long) -> Float,
        bpmTolerance: Float,
    ): List<Recommendation> {
        val analyzed = items.filter { features.containsKey(it.track.id.value) }.toMutableList()
        val others = items.filterNot { features.containsKey(it.track.id.value) }.toMutableList()
        val result = mutableListOf(seed)
        var previous = features[seed.track.id.value]
        while (analyzed.isNotEmpty()) {
            val from = previous
            val next = if (from == null) {
                analyzed.first()
            } else {
                analyzed.maxBy { candidate ->
                    val f = features.getValue(candidate.track.id.value)
                    var score = similarity(from.trackId.value, f.trackId.value)
                    if (bpmCompatible(from.bpm, f.bpm, bpmTolerance)) score += TRANSITION_BONUS
                    if (from.camelot.compatibleWith(f.camelot)) score += TRANSITION_BONUS
                    score
                }
            }
            analyzed.remove(next)
            result += next
            previous = features[next.track.id.value]
            // Una sin análisis cada [INTERLEAVE] para no dejarlas todas al final.
            if (result.size % INTERLEAVE == 0 && others.isNotEmpty()) result += others.removeAt(0)
        }
        result += others
        return result
    }

    private const val TRANSITION_BONUS = 0.15f
    private const val INTERLEAVE = 4
}
