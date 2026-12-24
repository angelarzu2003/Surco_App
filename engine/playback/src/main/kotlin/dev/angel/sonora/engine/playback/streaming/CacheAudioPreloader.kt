package dev.angel.sonora.engine.playback.streaming

import dev.angel.sonora.core.domain.diagnostics.awaitDetached
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.AudioPreloader
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.StreamResolver
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/**
 * [AudioPreloader] con la caché del reproductor: primero todas las direcciones (lo barato, también con datos móviles) y
 * después, solo con Wi-Fi, el comienzo del audio de cada una ([StreamingMediaSource.preloadStart]). En el teléfono el
 * arranque de una canción en línea era ~110 ms con archivo local contra ~800 ms en línea: casi todo era esa espera.
 */
@Singleton
class CacheAudioPreloader @Inject constructor(
    private val media: StreamingMediaSource,
    private val resolver: StreamResolver,
    private val network: NetworkStatus,
) : AudioPreloader {

    /** Al cancelar no se espera a que suelte la conexión: la búsqueda se quedaba con lo viejo ([awaitDetached]). */
    private val scope = backgroundScope(Dispatchers.IO)

    override suspend fun preload(items: List<Pair<TrackSource, String>>) {
        val remote = items.filter { (source, _) -> source.isRemote }
        if (remote.isEmpty() || !network.canStream.value) return
        scope.awaitDetached {
            resolver.prefetch(remote)
            if (!network.isMetered.value) preloadStarts(remote)
        }
    }

    private suspend fun preloadStarts(items: List<Pair<TrackSource, String>>) {
        for ((source, id) in items) {
            // La dirección que acaba de dejar lista [StreamResolver.prefetch]. Si no la consiguió, no se vuelve a pedir
            // aquí: con el límite corto de la que suena, esos intentos de más llegaban a bloquear YouTube.
            val resolved = resolver.lastServed(source, id) ?: continue
            runInterruptible(Dispatchers.IO) { media.preloadStart(RemoteTrack.remoteUri(source, id), resolved) }
        }
    }
}
