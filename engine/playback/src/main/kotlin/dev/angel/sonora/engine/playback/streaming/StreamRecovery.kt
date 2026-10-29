package dev.angel.sonora.engine.playback.streaming

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import dev.angel.sonora.core.domain.config.PlaybackConfig
import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Autorreparación durante la reproducción (ADR 0007):
 * - Si una canción en línea falla a mitad (403/410, corte de red), se descarta su URL, el proveedor suma
 *   un fallo y se vuelve a preparar en el mismo segundo: la cadena elige el siguiente plan.
 * - Si un archivo local no se puede leer o ya no hay más planes, pasa a la siguiente canción.
 * - Al cambiar de canción, resuelve por adelantado la actual y las siguientes de la cola.
 */
internal class StreamRecovery(
    private val player: Player,
    private val resolver: StreamResolver,
    private val network: NetworkStatus,
    private val scope: CoroutineScope,
    private val playbackConfig: PlaybackConfig,
    private val resilienceConfig: ResilienceConfig,
) : Player.Listener {

    private var recoveries = 0
    private var recoveringMediaId: String? = null

    override fun onPlayerError(error: PlaybackException) {
        val item = player.currentMediaItem
        val remote = item?.remoteKey()
        // Sin red no hay otro plan que pruebe: se pasa a la siguiente (las descargas y archivos locales sí suenan).
        val canRetry = item != null && remote != null && network.canStream.value && error.isRecoverable() &&
            recoveriesFor(item) < playbackConfig.maxStreamRecoveries
        if (canRetry) {
            recoveries++
            resolver.reportPlaybackFailure(remote.first, remote.second, error.errorCodeName)
            val position = player.currentPosition
            player.prepare()
            player.seekTo(position)
            player.play()
            return
        }
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.prepare()
            player.play()
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        prefetchFromCurrent()
    }

    fun prefetchFromCurrent() {
        val start = player.currentMediaItemIndex.takeIf { it >= 0 } ?: return
        val end = (start + resilienceConfig.prefetchAhead).coerceAtMost(player.mediaItemCount - 1)
        val upcoming = (start..end).mapNotNull { player.getMediaItemAt(it).remoteKey() }
        if (upcoming.isNotEmpty()) scope.launch(Dispatchers.IO) { resolver.prefetch(upcoming) }
    }

    private fun recoveriesFor(item: MediaItem): Int {
        if (recoveringMediaId != item.mediaId) {
            recoveringMediaId = item.mediaId
            recoveries = 0
        }
        return recoveries
    }

    /** Errores de red o de HTTP: otro plan puede arreglarlos. Un archivo dañado no. */
    private fun PlaybackException.isRecoverable(): Boolean = errorCode in RECOVERABLE

    private fun MediaItem.remoteKey(): Pair<TrackSource, String>? {
        val uri = localConfiguration?.uri ?: requestMetadata.mediaUri ?: return null
        return RemoteTrack.parseUri(uri.toString())
    }

    private companion object {
        val RECOVERABLE = setOf(
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        )
    }
}
