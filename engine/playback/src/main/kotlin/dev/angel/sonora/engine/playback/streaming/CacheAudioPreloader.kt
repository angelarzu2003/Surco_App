package dev.angel.sonora.engine.playback.streaming

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.AudioPreloader
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.StreamResolver
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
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

    override suspend fun preload(items: List<Pair<TrackSource, String>>) {
        val remote = items.filter { (source, _) -> source.isRemote }
        if (remote.isEmpty() || !network.canStream.value) return
        resolver.prefetch(remote)
        if (network.isMetered.value) return
        preloadStarts(remote)
        // Con lo normal ya listo, se busca en FLAC: si no aparece o tarda, la canción empieza igual de rápido.
        preloadStarts(resolver.upgrade(remote))
    }

    private suspend fun preloadStarts(items: List<Pair<TrackSource, String>>) {
        for ((source, id) in items) {
            val resolved = try {
                resolver.resolve(source, id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // Ningún plan la dio: al tocarla se intenta otra vez.
                continue
            }
            runInterruptible(Dispatchers.IO) { media.preloadStart(RemoteTrack.remoteUri(source, id), resolved) }
        }
    }
}
