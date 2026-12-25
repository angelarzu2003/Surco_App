package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.model.CircuitState
import dev.angel.sonora.core.domain.model.ProviderEvent
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.repository.ProviderHealthStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Reloj inyectable: las pruebas avanzan el tiempo sin esperar. */
fun interface Clock {
    fun nowMs(): Long
}

/**
 * Interruptor (circuit breaker) y puntaje de cada proveedor.
 * - 3 fallos seguidos abren el interruptor 15 min (30 s si el último fue de la red); luego pasa una sola petición de
 *   prueba (medio abierto).
 * - Puntaje = 0.6·éxito_24h + 0.3·(1 − latencia_norm) + 0.1·calidad_norm; el mejor va primero en la cadena.
 */
@Singleton
class ProviderHealth @Inject constructor(
    private val store: ProviderHealthStore,
    private val config: ResilienceConfig,
    private val clock: Clock,
) {
    private data class Circuit(
        val consecutiveFailures: Int = 0,
        val openedAtMs: Long? = null,
        val trialInFlight: Boolean = false,
        val cooldownMs: Long = 0,
    )

    private val mutex = Mutex()
    private val circuits = mutableMapOf<ProviderId, Circuit>()
    private val lastQuality = mutableMapOf<ProviderId, QualityLevel>()
    private val lastError = mutableMapOf<ProviderId, String>()
    private var events: MutableList<ProviderEvent>? = null

    private val _states = MutableStateFlow<Map<ProviderId, CircuitState>>(emptyMap())

    /** Estado del interruptor de cada proveedor, para el Diagnóstico. */
    val states: StateFlow<Map<ProviderId, CircuitState>> = _states.asStateFlow()

    /** ¿Se le puede pedir algo ahora? En medio abierto deja pasar solo una petición de prueba. */
    suspend fun tryAcquire(provider: ProviderId): Boolean = mutex.withLock {
        val circuit = circuits[provider] ?: return@withLock true
        val openedAt = circuit.openedAtMs ?: return@withLock true
        val cooledDown = clock.nowMs() - openedAt >= circuit.cooldownMs
        if (!cooledDown || circuit.trialInFlight) return@withLock false
        circuits[provider] = circuit.copy(trialInFlight = true)
        publish()
        true
    }

    /**
     * El intento terminó: si era la prueba de un plan bloqueado y no se anotó nada (cambiaste de canción, la canción
     * estaba borrada, una precarga lenta), se deja pasar otra. Sin esto la prueba quedaba "en curso" y el plan no volvía
     * a usarse hasta cerrar la app.
     */
    suspend fun release(provider: ProviderId) {
        mutex.withLock {
            val circuit = circuits[provider]?.takeIf { it.trialInFlight } ?: return@withLock
            circuits[provider] = circuit.copy(trialInFlight = false)
            publish()
        }
    }

    suspend fun recordSuccess(provider: ProviderId, latencyMs: Long, quality: QualityLevel?) {
        mutex.withLock {
            circuits[provider] = Circuit()
            quality?.let { lastQuality[provider] = it }
            publish()
        }
        append(ProviderEvent(provider, clock.nowMs(), success = true, latencyMs = latencyMs))
    }

    /** [network]: falló la red (tiempo agotado, sin conexión), no el proveedor; el bloqueo dura poco. */
    suspend fun recordFailure(provider: ProviderId, latencyMs: Long, error: String?, network: Boolean = false) {
        mutex.withLock {
            val previous = circuits[provider] ?: Circuit()
            val failures = previous.consecutiveFailures + 1
            val reopen = previous.openedAtMs != null || failures >= config.failuresToOpenCircuit
            val cooldown = if (network) config.networkCooldown else config.circuitCooldown
            circuits[provider] = Circuit(
                consecutiveFailures = failures,
                openedAtMs = if (reopen) clock.nowMs() else null,
                cooldownMs = cooldown.inWholeMilliseconds,
            )
            error?.let { lastError[provider] = it }
            publish()
        }
        append(ProviderEvent(provider, clock.nowMs(), success = false, latencyMs = latencyMs, error = error))
    }

    /** Ordena de mayor a menor puntaje; a igual puntaje se respeta el orden inicial A → B → C. */
    suspend fun order(providers: List<ProviderId>): List<ProviderId> {
        val scores = providers.associateWith { score(it) }
        return providers.sortedWith(compareByDescending<ProviderId> { scores.getValue(it) }.thenBy { it.ordinal })
    }

    suspend fun score(provider: ProviderId): Double {
        val recent = window().filter { it.provider == provider }
        val successRate = if (recent.isEmpty()) NEUTRAL else recent.count { it.success }.toDouble() / recent.size
        val latencies = recent.filter { it.success }.map { it.latencyMs }.sorted()
        val latencyTerm = if (latencies.isEmpty()) {
            NEUTRAL
        } else {
            val median = latencies[latencies.size / 2].toDouble()
            1.0 - (median / config.worstLatency.inWholeMilliseconds).coerceIn(0.0, 1.0)
        }
        val quality = mutex.withLock { lastQuality[provider] }?.let(::qualityNorm) ?: NEUTRAL
        return config.successWeight * successRate + config.latencyWeight * latencyTerm + config.qualityWeight * quality
    }

    suspend fun lastError(provider: ProviderId): String? = mutex.withLock { lastError[provider] }

    /** Estado del interruptor ahora mismo (pasa a "medio abierto" al cumplirse la pausa, sin esperar otro evento). */
    suspend fun circuitState(provider: ProviderId): CircuitState = mutex.withLock {
        val circuit = circuits[provider] ?: return@withLock CircuitState.CLOSED
        stateOf(circuit, clock.nowMs())
    }

    /** Eventos de la ventana (24 h); los más viejos se borran de la base. */
    suspend fun window(): List<ProviderEvent> {
        val since = clock.nowMs() - config.healthWindow.inWholeMilliseconds
        val loaded = loadEvents(since)
        return mutex.withLock {
            loaded.removeAll { it.atMs < since }
            loaded.toList()
        }
    }

    private suspend fun append(event: ProviderEvent) {
        val since = clock.nowMs() - config.healthWindow.inWholeMilliseconds
        loadEvents(since)
        mutex.withLock { events?.add(event) }
        store.record(event)
    }

    private suspend fun loadEvents(since: Long): MutableList<ProviderEvent> {
        mutex.withLock { events }?.let { return it }
        store.deleteBefore(since)
        val loaded = store.since(since).toMutableList()
        return mutex.withLock { events ?: loaded.also { events = it } }
    }

    private fun publish() {
        val now = clock.nowMs()
        _states.update { circuits.mapValues { (_, c) -> stateOf(c, now) } }
    }

    private fun stateOf(circuit: Circuit, now: Long): CircuitState {
        val openedAt = circuit.openedAtMs ?: return CircuitState.CLOSED
        val cooledDown = now - openedAt >= circuit.cooldownMs
        return if (circuit.trialInFlight || cooledDown) CircuitState.HALF_OPEN else CircuitState.OPEN
    }

    private fun qualityNorm(level: QualityLevel): Double = QUALITY_NORM[level] ?: NEUTRAL

    private companion object {
        /** Sin historial, un proveedor ni gana ni pierde. */
        const val NEUTRAL = 0.5

        /** Calidad normalizada 0–1 para el término de calidad del puntaje. */
        val QUALITY_NORM = mapOf(
            QualityLevel.HI_RES to 1.0,
            QualityLevel.LOSSLESS to 0.9,
            QualityLevel.HIGH to 0.75,
            QualityLevel.STANDARD to 0.5,
            QualityLevel.LOW to 0.25,
        )
    }
}
