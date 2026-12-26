package dev.angel.sonora.engine.playback.streaming

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import dev.angel.sonora.core.domain.config.PlaybackConfig
import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.AudioPreloader
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Autorreparación durante la reproducción (ADR 0007):
 * - Si una canción en línea falla a mitad (403/410, corte de red), se descarta su URL, el proveedor suma
 *   un fallo y se vuelve a preparar en el mismo segundo: la cadena elige el siguiente plan.
 * - Si el servidor rechaza la dirección mientras todavía suena lo ya cargado, el siguiente plan se prepara desde ese
 *   momento ([onAddressRejected]).
 * - Si se fue la red, espera en la misma canción y el mismo segundo y sigue sola al volver (3.0, bloque 1). Antes
 *   saltaba canciones que tampoco podían cargar y se quedaba parada aunque la red volviera.
 * - Si la canción cambió de archivo mientras sonaba (terminó de bajar), abre el nuevo en el mismo segundo.
 * - Si un archivo local no se puede leer o ya no hay más planes, pasa a la siguiente canción.
 * - Al cambiar de canción o de cola, resuelve por adelantado las siguientes.
 */
internal class StreamRecovery(
    private val player: Player,
    private val resolver: StreamResolver,
    private val network: NetworkStatus,
    private val scope: CoroutineScope,
    private val playbackConfig: PlaybackConfig,
    private val resilienceConfig: ResilienceConfig,
    private val preloader: AudioPreloader,
    /** Una que no abrió y se pasó a la siguiente: la pantalla lo dice. */
    private val onSkipped: (MediaItem, PlaybackException) -> Unit = { _, _ -> },
) : Player.Listener {

    private var recoveries = 0
    private var recoveringMediaId: String? = null

    /** Canciones saltadas seguidas por error sin que ninguna llegara a sonar. */
    private var skippedInARow = 0

    /** La espera a que vuelva la red, si se fue a mitad de una canción en línea. */
    private var waitingForNetwork: Job? = null

    /** Canciones cuya dirección rechazada ya se cambió por otra antes de que el reproductor se detuviera. */
    private val replacedEarly = mutableSetOf<String>()

    /**
     * El servidor rechazó la dirección de [item] (la que suena o la siguiente, que se carga por adelantado). El reproductor
     * no avisa hasta gastar lo que ya tenía: recién ahí se pedía otro plan y la música callaba unos 5 s (V2547A, 22/12).
     * Pedirlo ahora aprovecha esos segundos, y al detenerse la dirección nueva ya está lista.
     */
    fun onAddressRejected(item: MediaItem) {
        val remote = item.remoteKey() ?: return
        if (!network.canStream.value || !replacedEarly.add(item.mediaId)) return
        resolver.reportPlaybackFailure(remote.first, remote.second, REJECTED)
        scope.launch(Dispatchers.IO) { preloader.preload(listOf(remote)) }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        // Una que sí arrancó: lo de antes fue mala suerte con esas canciones, no un problema general.
        if (playbackState == Player.STATE_READY) skippedInARow = 0
    }

    override fun onPlayerError(error: PlaybackException) {
        if (RejectedAddressPolicy.fileChanged(error)) {
            val position = player.currentPosition
            player.prepare()
            player.seekTo(position)
            return
        }
        val item = player.currentMediaItem
        val remote = item?.remoteKey()
        val offline = !network.canStream.value && error.isRecoverable()
        if (item != null && remote != null && offline) {
            waitForNetwork(item.mediaId, player.currentPosition)
            return
        }
        // Sin red no hay otro plan que pruebe: se pasa a la siguiente (las descargas y archivos locales sí suenan).
        val canRetry = item != null && remote != null && network.canStream.value && error.isRecoverable() &&
            recoveriesFor(item) < recoveriesAllowed(error)
        if (canRetry) {
            recoveries++
            // Si ya se cambió al rechazarla, la dirección guardada es la nueva: descartarla tiraría la buena.
            if (!replacedEarly.remove(item.mediaId)) resolver.reportPlaybackFailure(remote.first, remote.second, error.errorCodeName)
            val position = player.currentPosition
            player.prepare()
            player.seekTo(position)
            player.play()
            return
        }
        // Si varias seguidas fallan, el problema no es la canción (red, YouTube cambió, planes caídos): en vez de
        // recorrer toda la cola en silencio, se detiene con el error a la vista.
        if (player.hasNextMediaItem() && skippedInARow < MAX_SKIPS_IN_A_ROW) skip(item, error)
    }

    private fun skip(failed: MediaItem?, error: PlaybackException) {
        // De una racha solo se dice la primera: es la que se eligió, y tres avisos seguidos no se alcanzan a leer.
        if (skippedInARow == 0 && failed != null) onSkipped(failed, error)
        skippedInARow++
        player.seekToNextMediaItem()
        player.prepare()
        player.play()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // Una cola nueva (el usuario eligió otra lista o canción) vuelve a tener sus intentos.
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
            skippedInARow = 0
            replacedEarly.clear()
        }
        // "Siguiente" o "Anterior" (también desde los audífonos o la notificación) con el reproductor detenido por un
        // error: cambiaba la canción y se quedaba en silencio. Con [Player.getPlayerError] solo tras un fallo: al
        // transmitir, el del teléfono también está detenido y no debe ponerse a sonar.
        val stoppedByError = player.playbackState == Player.STATE_IDLE && player.playerError != null
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && stoppedByError && player.playWhenReady) player.prepare()
        prefetchFromCurrent()
    }

    /**
     * Canciones que entran a la cola sin cambiar de canción: la radio de Selecciones rápidas llega cuando la primera ya
     * suena. Sin esto la segunda no se dejaba lista y se pedía con prisa justo al terminar la primera.
     */
    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) prefetchFromCurrent()
    }

    fun prefetchFromCurrent() {
        val start = player.currentMediaItemIndex.takeIf { it >= 0 } ?: return
        val end = (start + resilienceConfig.prefetchAhead).coerceAtMost(player.mediaItemCount - 1)
        // Desde la siguiente: la actual ya la pide el reproductor. Pedirla aquí también la hacía esperar a esta petición
        // (una sola a la vez por canción) y Diagnóstico la marcaba "dirección lista" aunque se estuviera pidiendo.
        val upcoming = (start + 1..end).mapNotNull { player.getMediaItemAt(it).remoteKey() }
        if (upcoming.isEmpty()) return
        // La siguiente queda lista también en audio: "Siguiente" suena enseguida. Las demás, solo con su dirección.
        val next = (start + 1).takeIf { it < player.mediaItemCount }?.let { player.getMediaItemAt(it).remoteKey() }
        scope.launch(Dispatchers.IO) {
            resolver.prefetch(upcoming)
            next?.let { preloader.preload(listOf(it)) }
        }
    }

    /** Sigue en [positionMs] cuando vuelve la red, solo si nadie cambió nada (la misma canción, sin pausa a mano). */
    private fun waitForNetwork(mediaId: String, positionMs: Long) {
        waitingForNetwork?.cancel()
        waitingForNetwork = scope.launch {
            val back = withTimeoutOrNull(NETWORK_WAIT_MS) { network.canStream.first { it } } ?: return@launch
            val untouched = player.currentMediaItem?.mediaId == mediaId && player.playWhenReady &&
                player.playbackState == Player.STATE_IDLE
            if (back && untouched) {
                player.prepare()
                player.seekTo(positionMs)
                player.play()
            }
        }
    }

    /** Si ya se probaron todas las fuentes, una vuelta más por si fue un tropiezo y se pasa a la siguiente canción. */
    private fun recoveriesAllowed(error: PlaybackException): Int =
        if (RejectedAddressPolicy.nothingLeft(error)) 1 else playbackConfig.maxStreamRecoveries

    private fun recoveriesFor(item: MediaItem): Int {
        if (recoveringMediaId != item.mediaId) {
            recoveringMediaId = item.mediaId
            recoveries = 0
        }
        return recoveries
    }

    /** Errores de red o de HTTP: otro plan puede arreglarlos. Un archivo dañado no. */
    private fun PlaybackException.isRecoverable(): Boolean = errorCode in RECOVERABLE

    private companion object {
        const val MAX_SKIPS_IN_A_ROW = 3

        /** El mismo nombre que da Media3 a un 4xx: así la cadena lo cuenta como rechazo del plan. */
        val REJECTED: String = PlaybackException.getErrorCodeName(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)

        /** Cuánto se espera a la red con la canción en pausa: después ya no se reanuda sola (que no suene de sorpresa). */
        const val NETWORK_WAIT_MS = 30 * 60_000L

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

/** La fuente y el id de una canción en línea (`sonora://fuente/id`); null para archivos locales. */
internal fun MediaItem.remoteKey(): Pair<TrackSource, String>? {
    val uri = localConfiguration?.uri ?: requestMetadata.mediaUri ?: return null
    return RemoteTrack.parseUri(uri.toString())
}
