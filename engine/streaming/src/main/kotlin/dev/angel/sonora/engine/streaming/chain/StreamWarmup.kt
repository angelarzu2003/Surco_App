package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.engine.streaming.di.StreamingScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Al abrir la app prepara los planes en segundo plano (el reproductor de YouTube de NewPipe) para que la primera canción
 * suene tan rápido como las demás. Espera a que haya red para escuchar en línea; una sola vez por proceso.
 */
@Singleton
class StreamWarmup @Inject constructor(
    private val resolver: StreamResolver,
    private val network: NetworkStatus,
    @StreamingScope private val scope: CoroutineScope,
) {
    private var started = false

    @Synchronized
    fun start() {
        if (started) return
        started = true
        // El ámbito de streaming corre en IO: nada de esto toca el hilo principal.
        scope.launch {
            network.canStream.first { it }
            resolver.prepare()
        }
    }
}
