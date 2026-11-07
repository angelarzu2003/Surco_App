package dev.angel.sonora.engine.playback.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.session.MediaSession
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.playback.CastController
import dev.angel.sonora.core.domain.playback.CastDevice
import dev.angel.sonora.core.domain.playback.CastError
import dev.angel.sonora.core.domain.playback.CastStatus
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.engine.playback.streaming.StreamingMediaSource
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Transmitir por DLNA ("Play To" de la Xbox, Smart TVs): busca los aparatos con SSDP, el teléfono sirve cada canción
 * por la red Wi-Fi y [CastPlayer] toma el lugar del reproductor en la sesión mientras dura.
 */
@OptIn(UnstableApi::class)
@Singleton
class DlnaCastController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val resolver: StreamResolver,
    private val media: StreamingMediaSource,
) : CastController {

    private val state = MutableStateFlow(CastStatus())
    override val status: StateFlow<CastStatus> = state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val renderers = ConcurrentHashMap<String, Pair<DlnaRenderer, String>>()
    private var searchJob: Job? = null

    private var session: MediaSession? = null
    private var local: Player? = null
    private var active: CastPlayer? = null
    private var server: CastServer? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    /** El servicio de reproducción presta su sesión y su reproductor. */
    fun attach(session: MediaSession, player: Player) {
        this.session = session
        local = player
    }

    fun detach() {
        disconnect()
        session = null
        local = null
    }

    override fun search() {
        if (searchJob?.isActive == true) return
        if (!onWifi()) {
            state.update { it.copy(error = CastError.NO_WIFI) }
            return
        }
        state.update { it.copy(searching = true, error = null) }
        searchJob = scope.launch {
            val found = withContext(Dispatchers.IO) { discover() }
            found.forEach { (renderer, host) -> renderers[renderer.device.id] = renderer to host }
            val devices = found.map { it.first.device }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
            state.update {
                it.copy(searching = false, devices = devices, error = if (devices.isEmpty()) CastError.NOTHING_FOUND else null)
            }
        }
    }

    private suspend fun discover(): List<Pair<DlnaRenderer, String>> {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        // Sin este permiso Android descarta lo que llega por multidifusión en la red.
        val multicast = wifi?.createMulticastLock("surco-cast")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        return try {
            val locations = try {
                Ssdp.discover()
            } catch (_: IOException) {
                emptySet()
            }
            describeAll(locations)
        } finally {
            multicast?.release()
        }
    }

    private suspend fun describeAll(locations: Set<String>): List<Pair<DlnaRenderer, String>> = coroutineScope {
        locations.map { location ->
            async(Dispatchers.IO) {
                try {
                    DlnaRenderer.describe(location)
                } catch (_: IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
        }.awaitAll().filterNotNull()
    }

    override fun connect(device: CastDevice) {
        val (renderer, host) = renderers[device.id] ?: return
        val session = session
        val local = local
        if (session == null || local == null || local.mediaItemCount == 0) {
            state.update { it.copy(error = CastError.NOT_PLAYING) }
            return
        }
        if (active != null) disconnect()
        state.update { it.copy(connecting = device, error = null) }
        val castServer = CastServer(media::castDataSource)
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    castServer.start()
                    // Que el aparato responda antes de soltar el reproductor del teléfono.
                    renderer.transportState()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                castServer.stop()
                state.update { it.copy(connecting = null, error = CastError.DEVICE_FAILED) }
                return@launch
            }
            server = castServer
            val player = CastPlayer(local, renderer, { item -> publish(castServer, host, item) }, scope) {
                disconnect(CastError.DEVICE_FAILED)
            }
            active = player
            holdLocks()
            session.player = player
            player.start()
            state.update { it.copy(connecting = null, connected = device) }
        }
    }

    override fun disconnect() = disconnect(null)

    private fun disconnect(error: CastError?) {
        val player = active ?: run {
            state.update { it.copy(connecting = null, error = error ?: it.error) }
            return
        }
        active = null
        val (positionMs, _) = player.finish()
        val local = local
        if (local != null) {
            session?.player = local
            // Sigue en el teléfono donde iba, en pausa: que no suene de golpe por la bocina.
            local.seekTo(local.currentMediaItemIndex, positionMs)
            local.playWhenReady = false
            local.prepare()
        }
        server?.stop()
        server = null
        releaseLocks()
        state.update { it.copy(connected = null, connecting = null, error = error) }
    }

    /** Publica la canción y arma lo que se le manda al aparato (dirección y datos para su pantalla). */
    private suspend fun publish(server: CastServer, host: String, item: MediaItem): Pair<String, String> {
        val uri = (item.localConfiguration?.uri ?: item.requestMetadata.mediaUri)?.toString() ?: throw IOException("Sin dirección")
        val remote = RemoteTrack.parseUri(uri)
        val entry = if (remote != null) {
            val resolved = resolver.resolveFor(remote.first, remote.second, ::playableOnDevice)
            CastServer.Entry(cleanMime(resolved.candidate.mimeType)) { position -> media.castSpec(uri, resolved, position) }
        } else {
            val mime = context.contentResolver.getType(uri.toUri()) ?: mimeFromName(uri)
            CastServer.Entry(cleanMime(mime)) { position -> DataSpec.Builder().setUri(uri).setPosition(position).build() }
        }
        val url = server.publish(host, entry, extensionFor(entry.mime))
        val meta = item.mediaMetadata
        val didl = DlnaRenderer.didl(
            url = url,
            mime = entry.mime,
            title = meta.title?.toString().orEmpty(),
            artist = meta.artist?.toString().orEmpty(),
            album = meta.albumTitle?.toString(),
            artworkUrl = meta.artworkUri?.toString(),
        )
        return url to didl
    }

    private fun onWifi(): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /** Mientras se transmite, el teléfono sigue sirviendo audio aunque la pantalla esté apagada. */
    @Suppress("DEPRECATION")
    private fun holdLocks() {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        wifiLock = wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "surco-cast")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        val power = context.getSystemService(PowerManager::class.java)
        wakeLock = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "surco:cast")?.apply {
            setReferenceCounted(false)
            acquire(MAX_WAKE_MS)
        }
    }

    private fun releaseLocks() {
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    internal companion object {
        /** Tope por si algo falla y nadie suelta el bloqueo: 6 horas. */
        private const val MAX_WAKE_MS = 6L * 60 * 60 * 1000

        /** Lo que reproducen la Xbox y casi todos los aparatos DLNA; Opus/WebM casi ninguno. */
        fun playableOnDevice(candidate: StreamCandidate): Boolean {
            val mime = candidate.mimeType?.lowercase() ?: return false
            return listOf("mp4", "m4a", "aac", "mpeg", "mp3", "flac", "wav").any { it in mime } && "webm" !in mime && "opus" !in mime
        }

        fun cleanMime(mime: String?): String = mime?.substringBefore(';')?.trim()?.lowercase()?.ifEmpty { null } ?: "audio/mpeg"

        fun mimeFromName(uri: String): String = when (uri.substringAfterLast('.', "").lowercase()) {
            "m4a", "mp4", "aac" -> "audio/mp4"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            else -> "audio/mpeg"
        }

        fun extensionFor(mime: String): String = when {
            "mp4" in mime || "m4a" in mime || "aac" in mime -> "m4a"
            "flac" in mime -> "flac"
            "wav" in mime -> "wav"
            "ogg" in mime -> "ogg"
            "webm" in mime -> "webm"
            else -> "mp3"
        }
    }
}
