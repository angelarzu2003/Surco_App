package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.ProviderStatus
import dev.angel.sonora.core.domain.repository.ProviderHealthStore
import dev.angel.sonora.core.domain.streaming.ProviderDiagnostics
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import javax.inject.Inject
import kotlin.math.ceil
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow

/** Estado de cada plan para la pantalla Diagnóstico: interruptor, éxitos/fallos 24 h, latencia p95 y puntaje. */
class DefaultProviderDiagnostics @Inject constructor(
    private val providers: Set<@JvmSuppressWildcards SourceProvider>,
    private val settings: CurrentSettings,
    private val store: ProviderHealthStore,
    private val health: ProviderHealth,
    private val config: ResilienceConfig,
    private val clock: Clock,
) : ProviderDiagnostics {

    /** Se recalcula con cada evento y cada [REFRESH_MS], así la ventana de 24 h y las pausas avanzan solas. */
    override fun observe(): Flow<List<ProviderStatus>> {
        val ticker = flow {
            while (true) {
                emit(Unit)
                delay(REFRESH_MS)
            }
        }
        return combine(settings.flow, store.observeSince(0), health.states, ticker) { current, all, _, _ ->
            val since = clock.nowMs() - config.healthWindow.inWholeMilliseconds
            val events = all.filter { it.atMs >= since }
            val enabled = providers.filter { it.isEnabled(current) }.map { it.id }.toSet()
            val shown = providers.map { it.id } + ProviderId.FALLBACK
            shown.sortedBy { it.ordinal }.map { id ->
                val own = events.filter { it.provider == id }
                val latencies = own.filter { it.success }.map { it.latencyMs }.sorted()
                val lastFailure = own.lastOrNull { !it.success }
                ProviderStatus(
                    provider = id,
                    enabled = id == ProviderId.FALLBACK || id in enabled,
                    circuit = health.circuitState(id),
                    successes24h = own.count { it.success },
                    failures24h = own.count { !it.success },
                    latencyP95Ms = latencies.takeIf { it.isNotEmpty() }?.let { it[percentileIndex(it.size)] },
                    score = health.score(id),
                    lastError = lastFailure?.error,
                    lastFailureAtMs = lastFailure?.atMs,
                )
            }
        }
    }

    private fun percentileIndex(size: Int): Int = (ceil(size * P95) - 1).toInt().coerceIn(0, size - 1)

    private companion object {
        const val P95 = 0.95
        const val REFRESH_MS = 30_000L
    }
}
