package dev.angel.sonora.core.domain.model

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * "Fluidez de la pantalla" ofrece las frecuencias que tiene la pantalla de cada teléfono, no una lista fija: en uno de
 * 60 Hz solo 60 (y entonces no hay nada que elegir), en otro 60, 90, 120 y 144.
 */
object RefreshRates {
    /** Debajo de esto son modos de reposo de las pantallas LTPO (1, 10, 24 Hz): no sirven para usar la app. */
    const val MIN_OFFERED = 30

    /** Valores que se aceptan al leer los ajustes guardados (además de [AppSettings.REFRESH_RATE_MAX], de antes). */
    val VALID = 1..1_000

    /** Las frecuencias de la pantalla, redondeadas (59.94 → 60), sin repetir y de menor a mayor. */
    fun offered(rates: Collection<Float>): List<Int> = rates.map { it.roundToInt() }.filter { it >= MIN_OFFERED }.distinct().sorted()

    /**
     * Cuál marcar: la guardada si la pantalla la tiene; "la máxima" (de versiones anteriores) es la más alta; si no, la
     * más cercana, que es la que de verdad se aplica. null si la pantalla no dijo ninguna.
     */
    fun shown(stored: Int, offered: List<Int>): Int? = when {
        offered.isEmpty() -> null
        stored == AppSettings.REFRESH_RATE_MAX -> offered.last()
        stored in offered -> stored
        else -> offered.minBy { abs(it - stored) }
    }
}
