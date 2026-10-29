package dev.angel.sonora.core.domain.ordering

/**
 * Posiciones fraccionales para listas reordenables: mover un elemento solo cambia su propia
 * posición (el punto medio entre sus nuevos vecinos), nunca la de toda la lista.
 */
object FractionalPosition {
    const val STEP = 1024.0

    /** Si dos vecinas quedan más cerca que esto, conviene renumerar la lista. */
    const val MIN_GAP = 1e-9

    fun append(last: Double?): Double = (last ?: 0.0) + STEP

    fun between(before: Double?, after: Double?): Double = when {
        before == null && after == null -> STEP
        before == null -> after!! - STEP
        after == null -> before + STEP
        else -> before + (after - before) / 2
    }

    fun needsRebalance(before: Double?, after: Double?): Boolean = before != null && after != null && after - before < MIN_GAP * 2

    /** Posiciones limpias para [count] elementos: STEP, 2·STEP, 3·STEP… */
    fun evenlySpaced(count: Int): List<Double> = List(count) { (it + 1) * STEP }

    /**
     * Nueva posición para el elemento que estaba en [from] y queda en [to].
     * [ordered] son las posiciones actuales en orden. Devuelve null si hace falta renumerar primero.
     */
    fun forMove(ordered: List<Double>, from: Int, to: Int): Double? {
        require(from in ordered.indices && to in ordered.indices) { "Índices fuera de rango" }
        if (from == to) return ordered[from]
        val without = ordered.toMutableList().apply { removeAt(from) }
        val before = without.getOrNull(to - 1)
        val after = without.getOrNull(to)
        if (needsRebalance(before, after)) return null
        return between(before, after)
    }
}
