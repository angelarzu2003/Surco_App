package dev.angel.sonora.engine.streaming.net

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.isActive

/** La red en uso según Android: [UNCONFIRMED] es que hay red, pero su prueba de internet no pasó (o aún no termina). */
internal enum class LinkState { NONE, UNCONFIRMED, CONFIRMED }

/** [network] distingue dos redes en el mismo estado: al cambiar de una a otra hay que volver a comprobar. */
internal data class Link(val state: LinkState, val network: Long = 0)

/**
 * Si hay internet. A lo que Android confirma se le cree; lo que no, se comprueba con [probe] y se repite cada vez más
 * espaciado mientras la red siga igual. Hasta tener respuesta se mantiene lo último que se sabía.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<Link>.reachable(probe: suspend () -> Boolean): Flow<Boolean> = distinctUntilChanged()
    .transformLatest { link ->
        when (link.state) {
            LinkState.NONE -> emit(false)

            LinkState.CONFIRMED -> emit(true)

            LinkState.UNCONFIRMED -> {
                var wait = FIRST_RETRY_MS
                while (currentCoroutineContext().isActive) {
                    val works = probe()
                    emit(works)
                    delay(if (works) RECHECK_MS else wait)
                    wait = if (works) FIRST_RETRY_MS else (wait * 2).coerceAtMost(RECHECK_MS)
                }
            }
        }
    }
    .distinctUntilChanged()

internal const val FIRST_RETRY_MS = 5_000L
internal const val RECHECK_MS = 300_000L
