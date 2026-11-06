package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.Recommendation

/**
 * "Selecciones rápidas" cambia poco a poco: en cada actualización entran como mucho [MAX_CHANGES] canciones nuevas y
 * cada una ocupa el lugar de la que sale, así que el resto se queda donde estaba. Salen primero las que ya escuchaste
 * desde la última vez y luego las que ya no están entre lo que se calculó ahora (el gusto se movió), empezando por las
 * de abajo. Lo que ya no se puede recomendar (No me gusta, ya está en el teléfono, no es música) sale siempre, aunque
 * pase de [MAX_CHANGES].
 */
internal object GradualMix {
    /** Canciones que cambian, como máximo, en cada actualización. */
    const val MAX_CHANGES = 2

    /**
     * [previous] lo que se mostraba; [fresh] lo que se calculó ahora (mejor primero); [usable] dice si algo de antes se
     * puede seguir mostrando; [heard] si ya se escuchó desde la última vez.
     */
    fun blend(previous: Mix?, fresh: Mix?, usable: (Recommendation) -> Boolean, heard: (Recommendation) -> Boolean = { false }): Mix? {
        if (previous == null || fresh == null || previous.items.isEmpty()) return fresh
        val slots: MutableList<Recommendation?> = previous.items.distinctBy { it.track.id }.map { it.takeIf(usable) }.toMutableList()
        val present = slots.filterNotNull().mapTo(HashSet()) { it.track.id }
        val candidates = ArrayDeque(fresh.items.filterNot { it.track.id in present }.distinctBy { it.track.id })
        val freshIds = fresh.items.mapTo(HashSet()) { it.track.id }

        // Lo que ya no sirve deja su lugar (aunque no haya con qué llenarlo).
        slots.indices.filter { slots[it] == null }.forEach { index -> slots[index] = candidates.removeFirstOrNull() }
        // Hasta MAX_CHANGES más: lo escuchado primero, luego lo que ya no se calculó; de abajo hacia arriba.
        slots.indices
            .filter { index -> slots[index]?.let { heard(it) || it.track.id !in freshIds } == true }
            .sortedWith(compareByDescending<Int> { heard(slots[it]!!) }.thenByDescending { it })
            .take(minOf(MAX_CHANGES, candidates.size))
            .sorted()
            .forEach { index -> slots[index] = candidates.removeFirst() }
        // Si ahora caben más que antes, se completan los huecos al final.
        val kept = slots.filterNotNull()
        return fresh.copy(items = kept + candidates.take((fresh.items.size - kept.size).coerceAtLeast(0)))
    }
}
