package dev.angel.sonora.engine.youtube

import kotlinx.coroutines.delay

/**
 * El paso de las búsquedas seguidas (importar una lista). YouTube Music deja de contestarle a quien pregunta sin parar. Medido el
 * 28/12/2026: rechazó a las 108 peticiones en 51 segundos, y a unas 70 en 75 segundos cuando las primeras 30 iban de corrido; una
 * cada 2 segundos aguantó las 200 que se le hicieron. Por eso solo [BURST] salen sin esperar y las demás van a ese paso. Lo que se
 * busca a mano mientras tanto cuenta, pero no espera.
 */
internal class SearchPace(private val nowMs: () -> Long = { System.nanoTime() / NANOS_PER_MS }) {
    /** Cuándo se habría terminado de pedir todo lo de hasta ahora, a una petición cada [EVERY_MS]. */
    private var doneAtMs = Long.MIN_VALUE

    @Synchronized
    fun onSearch() {
        doneAtMs = maxOf(doneAtMs, nowMs()) + EVERY_MS
    }

    /** Lo que falta para la siguiente. */
    @Synchronized
    fun waitMs(): Long = if (doneAtMs == Long.MIN_VALUE) 0 else (doneAtMs - nowMs() - BURST * EVERY_MS).coerceAtLeast(0)

    suspend fun awaitTurn() = delay(waitMs())

    companion object {
        const val BURST = 5
        const val EVERY_MS = 2_000L
        private const val NANOS_PER_MS = 1_000_000L
    }
}
