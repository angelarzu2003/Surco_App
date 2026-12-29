package dev.angel.sonora.core.domain.model

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * De la frecuencia de la pantalla se encarga Rendimiento ([PerformanceMode.refreshRateHz]); Ajustes dice a cuánto queda en
 * este teléfono: en uno de 60 Hz siempre 60 (y no se menciona), en otro 60, 120 o 144.
 */
object RefreshRates {
    /** Más que cualquier pantalla: la más cercana es siempre la más alta que tenga. */
    const val HIGHEST = 1_000

    /** Debajo de esto son modos de reposo de las pantallas LTPO (1, 10, 24 Hz): no sirven para usar la app. */
    const val MIN_OFFERED = 30

    /** Las frecuencias de la pantalla, redondeadas (59.94 → 60), sin repetir y de menor a mayor. */
    fun offered(rates: Collection<Float>): List<Int> = rates.map { it.roundToInt() }.filter { it >= MIN_OFFERED }.distinct().sorted()

    /** A cuánto queda de verdad al pedir [hz]: la más cercana de las que tiene. null si la pantalla no dijo ninguna. */
    fun nearest(hz: Int, offered: List<Int>): Int? = offered.minByOrNull { abs(it - hz) }
}
