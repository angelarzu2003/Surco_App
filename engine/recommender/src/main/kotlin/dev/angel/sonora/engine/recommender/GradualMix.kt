package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.Recommendation
import kotlin.math.ceil

/**
 * "Selecciones rápidas" cambia poco a poco. Antes cada 5 escuchas se rehacía de cero con lo último que sonó, así que
 * oír 3 canciones de otro estilo cambiaba todo el feed de género y de artistas. Ahora se conserva la mayor parte de lo
 * anterior (lo que ya demostró ser tu gusto) y solo una parte entra nueva; lo que ya escuchaste desde la última vez o
 * ya no se puede recomendar sale primero, para no repetir.
 */
internal object GradualMix {
    /** Lo que entra nuevo en cada actualización, como máximo (si sobra lugar, entra más para no dejar huecos). */
    const val MAX_NEW_SHARE = 0.3f

    /**
     * [previous] lo que se mostraba; [fresh] lo que se calculó ahora (mejor primero); [stillGood] dice si algo de antes
     * se puede seguir mostrando (no se escuchó desde la última vez, no se rechazó, sigue siendo música).
     */
    fun blend(previous: Mix?, fresh: Mix?, stillGood: (Recommendation) -> Boolean): Mix? {
        if (previous == null || fresh == null || previous.items.isEmpty()) return fresh
        val size = fresh.items.size.coerceAtLeast(previous.items.size)
        val maxNew = ceil(size * MAX_NEW_SHARE).toInt()
        val kept = previous.items.filter(stillGood).distinctBy { it.track.id }.take(size - minOf(maxNew, fresh.items.size))
        val keptIds = kept.mapTo(HashSet()) { it.track.id }
        val added = fresh.items.filterNot { it.track.id in keptIds }.take(size - kept.size)
        // Lo nuevo se reparte entre lo que se queda en vez de ir todo junto al principio o al final.
        return fresh.copy(items = interleave(kept, added))
    }

    private fun interleave(kept: List<Recommendation>, added: List<Recommendation>): List<Recommendation> {
        if (added.isEmpty()) return kept
        if (kept.isEmpty()) return added
        val every = (kept.size + added.size) / added.size
        val result = ArrayList<Recommendation>(kept.size + added.size)
        val newOnes = added.iterator()
        kept.forEachIndexed { index, item ->
            if (index % every == every - 1 && newOnes.hasNext()) result += newOnes.next()
            result += item
        }
        newOnes.forEachRemaining { result += it }
        return result
    }
}
