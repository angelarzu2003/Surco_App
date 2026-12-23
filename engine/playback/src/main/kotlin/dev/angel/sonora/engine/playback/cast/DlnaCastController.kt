package dev.angel.sonora.engine.playback.cast

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.session.MediaSession
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.playback.BROWSER_DEVICE
import dev.angel.sonora.core.domain.playback.CastController
import dev.angel.sonora.core.domain.playback.CastDevice
import dev.angel.sonora.core.domain.playback.CastError
import dev.angel.sonora.core.domain.playback.CastStatus
import dev.angel.sonora.core.domain.playback.CastVideo
import dev.angel.sonora.core.domain.playback.LOCAL_NETWORK_PERMISSION
import dev.angel.sonora.core.domain.playback.LOCAL_NETWORK_SDK
import dev.angel.sonora.core.domain.playback.VideoCastSource
import dev.angel.sonora.core.domain.playback.VideoCastStatus
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.engine.playback.R
import dev.angel.sonora.engine.playback.streaming.StreamingMediaSource
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
    private val diagnostics: Diagnostics,
    private val videoSource: VideoCastSource,
) : CastController {

    private val state = MutableStateFlow(CastStatus())
    override val status: StateFlow<CastStatus> = state.asStateFlow()

    private val scope = backgroundScope(Dispatchers.Main.immediate)
    private val renderers = ConcurrentHashMap<String, Pair<DlnaRenderer, String>>()
    private var searchJob: Job? = null
    private var connectJob: Job? = null

    /** El "detente" de la transmisión anterior: la nueva lo espera, o llegaría después y la cortaría. */
    private var closing: Job? = null

    private var session: MediaSession? = null
    private var local: Player? = null
    private var hooks: Hooks? = null
    private var active: CastPlayer? = null
    private var server: CastServer? = null
    private val locks = CastLocks(context)

    /** Lo que el servicio necesita saber al transmitir (para que las escuchas cuenten igual que en el teléfono). */
    class Hooks(
        /** El reproductor que ve la app cambió (el de la Xbox o de vuelta el del teléfono). */
        val onPlayerChanged: (Player) -> Unit,
        /** La canción terminó en el aparato y se pasa sola a la siguiente: fue una escucha completa. */
        val onCompleted: () -> Unit,
        /** El temporizador de apagado pidió parar al terminar la canción. */
        val stopsAfterTrack: () -> Boolean,
        val onStoppedAfterTrack: () -> Unit,
    )

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val browserMemory by lazy { BrowserMemory(prefs) }

    /** El servicio de reproducción presta su sesión y su reproductor. */
    fun attach(session: MediaSession, player: Player, hooks: Hooks) {
        this.session = session
        local = player
        this.hooks = hooks
    }

    fun detach() {
        disconnect()
        session = null
        local = null
        hooks = null
    }

    override fun search() {
        if (searchJob?.isActive == true) return
        if (!onWifi()) {
            state.update { it.copy(error = CastError.NO_WIFI) }
            return
        }
        if (!localNetworkAllowed()) {
            diagnostics.event(AREA, "sin permiso de red local: Android no deja buscar aparatos")
            state.update { it.copy(error = CastError.NO_PERMISSION, devices = emptyList()) }
            return
        }
        state.update { it.copy(searching = true, error = null) }
        searchJob = scope.launch {
            val found = withContext(Dispatchers.IO) { discover() }
            found.forEach { (renderer, host) -> renderers[renderer.device.id] = renderer to host }
            // La última que se usó, primero.
            val last = prefs.getString(LAST_ID, null)
            val devices = found.map { it.first.device }.distinctBy { it.id }
                .sortedWith(compareBy<CastDevice> { it.id != last }.thenBy { it.name.lowercase() })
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
            } catch (e: IOException) {
                Faults.note(ErrorCode.CAST_DISCOVER, e)
                emptySet()
            }
            // La última Xbox se pregunta directo: aparece aunque la red no deje pasar la búsqueda.
            // Lo guardado también es entrada no confiable (otra versión, otra red): solo si es una IP privada.
            val last = prefs.getString(LAST_LOCATION, null)?.takeIf { Ssdp.trustedLocation(it, sender = null) }
            describeAll(locations + listOfNotNull(last))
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
        connectJob?.cancel()
        if (active != null) disconnect()
        stopBrowser()
        // Un video que se estaba viendo ahí o en otro aparato: solo se transmite una cosa a la vez.
        stopVideo()
        diagnostics.event(AREA, "conectando a ${device.model ?: "aparato"} (${if (needsWav(device)) "WAV" else "original"})")
        state.update { it.copy(connecting = device, error = null) }
        val castServer = CastServer(newSource = media::castDataSource)
        connectJob = scope.launch {
            try {
                awaitClosing()
                withContext(Dispatchers.IO) {
                    castServer.start(bindAddress(host))
                    // Que el aparato responda antes de soltar el reproductor del teléfono.
                    renderer.transportState()
                }
            } catch (e: CancellationException) {
                castServer.stop()
                throw e
            } catch (e: IOException) {
                Faults.note(ErrorCode.CAST_CONNECT, e)
                castServer.stop()
                diagnostics.event(AREA, "el aparato no respondió")
                state.update { it.copy(connecting = null, error = CastError.DEVICE_FAILED) }
                return@launch
            }
            scope.launch(Dispatchers.IO) { logWhatDeviceGot(renderer) }
            prefs.edit { putString(LAST_ID, device.id).putString(LAST_LOCATION, renderer.location) }
            begin(device, renderer, castServer, device.name) { item, ahead ->
                publish(castServer, host, item, ahead, alwaysWav = needsWav(device))
            }
        }
    }

    /** La música pasa al aparato: [CastPlayer] toma el lugar del reproductor del teléfono en la sesión. */
    private fun begin(
        device: CastDevice,
        renderer: CastRenderer,
        castServer: CastServer,
        label: String,
        publish: suspend (MediaItem, Boolean) -> Pair<String, String>,
    ) {
        val session = session ?: return
        val local = local ?: return
        server = castServer
        val player = CastPlayer(
            local = local,
            renderer = renderer,
            publish = publish,
            scope = scope,
            deviceLabel = context.getString(R.string.cast_on_device, label),
            onCompleted = { hooks?.onCompleted?.invoke() },
            stopsAfterTrack = { hooks?.stopsAfterTrack?.invoke() == true },
            onStoppedAfterTrack = { hooks?.onStoppedAfterTrack?.invoke() },
            onLost = { disconnect(CastError.DEVICE_FAILED) },
            log = { diagnostics.event(AREA, it) },
        )
        active = player
        locks.hold()
        session.player = player
        hooks?.onPlayerChanged?.invoke(player)
        player.start()
        state.update { it.copy(connecting = null, connected = device) }
    }

    /** La página para el navegador, abierta y esperando (o ya sonando ahí). */
    private class BrowserSession(val server: CastServer, val renderer: BrowserRenderer, val host: String) {
        var queueJob: Job? = null
        var address: String? = null
    }

    private var browser: BrowserSession? = null

    /**
     * Transmitir a la página de Surco en un navegador (pedido del dueño, 19/12: Play To de la Xbox no funcionaba; "que se
     * vea como cuando transmites desde YouTube Music"). El teléfono sirve la página y las canciones en una dirección fija
     * (IP, puerto y código de 4 cifras de este teléfono) para que Edge de la Xbox la recuerde.
     */
    override fun castToBrowser() {
        val problem = when {
            !onWifi() -> CastError.NO_WIFI
            !localNetworkAllowed() -> CastError.NO_PERMISSION
            session == null || (local?.mediaItemCount ?: 0) == 0 -> CastError.NOT_PLAYING
            else -> null
        }
        val host = wifiAddress()
        if (problem != null || host == null) {
            state.update { it.copy(error = problem ?: CastError.NO_WIFI) }
            return
        }
        connectJob?.cancel()
        if (active != null) disconnect()
        stopBrowser()
        val renderer = BrowserRenderer(SystemClock::elapsedRealtime)
        val code = browserMemory.code()
        val castServer = CastServer(WebCastSite(code, ::browserPage, renderer), media::castDataSource)
        val waiting = BrowserSession(castServer, renderer, host)
        browser = waiting
        state.update { it.copy(connecting = BROWSER_DEVICE, error = null, browserAddress = null) }
        scope.launch {
            try {
                withContext(Dispatchers.IO) { castServer.start(bindAddress(host), BROWSER_PORT) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Faults.note(ErrorCode.CAST_BROWSER, e)
                stopBrowser()
                state.update { it.copy(connecting = null, error = CastError.DEVICE_FAILED) }
                return@launch
            }
            if (browser === waiting) announceBrowser(waiting, "$host:${castServer.port}/$code")
        }
    }

    /** La página ya se puede abrir: se muestra la dirección y se espera el "Escuchar aquí". */
    private fun announceBrowser(waiting: BrowserSession, address: String) {
        waiting.renderer.onReady = { scope.launch { beginBrowser(waiting) } }
        waiting.address = address
        diagnostics.event(AREA, "página para el navegador lista (puerto ${address.substringAfter(':').substringBefore('/')})")
        val seen = browserMemory.seen(address)
        state.update { it.copy(browserAddress = address, browserKnown = seen.known, browserMoved = seen.moved) }
    }

    /** En el navegador presionaron "Escuchar aquí". */
    private fun beginBrowser(session: BrowserSession) {
        if (browser !== session || active != null) return
        if ((local?.mediaItemCount ?: 0) == 0) {
            disconnect(CastError.NOT_PLAYING)
            return
        }
        stopVideo()
        diagnostics.event(AREA, "el navegador tomó la música")
        // Funcionó en esta dirección: la próxima vez se da por anclada en la Xbox (y se avisa si cambia).
        session.address?.let(browserMemory::remember)
        begin(BROWSER_DEVICE, session.renderer, session.server, context.getString(R.string.cast_browser)) { item, ahead ->
            publishForBrowser(session, item, ahead)
        }
        session.queueJob = scope.launch {
            while (true) {
                session.renderer.upcoming = local?.let { BrowserMemory.upcoming(it, UPCOMING) } ?: "[]"
                delay(QUEUE_REFRESH_MS)
            }
        }
    }

    /** La canción tal cual (el navegador abre AAC, MP3, FLAC y Opus) y su portada grande, del mismo servidor. */
    private suspend fun publishForBrowser(session: BrowserSession, item: MediaItem, ahead: Boolean): Pair<String, String> {
        val original = original(item, ahead)
        val meta = item.mediaMetadata
        val cover = covers(meta.artworkUri?.toString())?.large?.let {
            publishCover(session.server, session.host, it, ArtworkSizes.LARGE_PROFILE)
        }
        val url = session.server.publish(session.host, original, extensionFor(original.mime))
        val next = if (ahead) " (la siguiente)" else ""
        diagnostics.event(AREA, "canción ${original.mime} al navegador$next, portada ${if (cover == null) "no" else "sí"}")
        val json = WebJson.song(
            title = meta.title?.toString().orEmpty(),
            artist = meta.artist?.toString().orEmpty(),
            album = meta.albumTitle?.toString(),
            cover = cover,
            durationMs = meta.durationMs,
        )
        return url to json
    }

    private val pageBytes by lazy { context.resources.openRawResource(R.raw.cast_browser_page).use { it.readBytes() } }

    private fun browserPage(): ByteArray = pageBytes

    /** La IPv4 del teléfono en el Wi-Fi; null si no hay. */
    private fun wifiAddress(): String? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val links = connectivity.getLinkProperties(connectivity.activeNetwork) ?: return null
        return links.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    }

    /** Cierra la página del navegador si estaba esperando (si ya sonaba ahí, [disconnect] la cierra). */
    private fun stopBrowser() {
        val waiting = browser ?: return
        browser = null
        waiting.queueJob?.cancel()
        if (active == null) {
            scope.launch(Dispatchers.IO) { waiting.server.stop() }
            state.update { it.copy(connecting = null, browserAddress = null) }
        }
    }

    override fun disconnect() = disconnect(null)

    private val videoState = MutableStateFlow<VideoCastStatus?>(null)
    override val videoStatus: StateFlow<VideoCastStatus?> = videoState.asStateFlow()
    private var videoServer: CastServer? = null
    private var videoTarget: VideoTarget? = null
    private var videoJob: Job? = null

    /** Dónde se está viendo el video y desde qué momento se le mandó por última vez. */
    private class VideoTarget(val renderer: DlnaRenderer, val host: String, val video: CastVideo, @Volatile var offsetMs: Long = 0)

    /**
     * Un video de YouTube a la Xbox o la TV (pedido del dueño, 29/11: "desde nuestro propio reproductor, en 1080p"). El
     * teléfono junta imagen y sonido en MPEG-TS ([VideoCastSource]) y lo sirve; adelantar le vuelve a mandar el video
     * desde ese momento (funciona en cualquier aparato, aunque no sepa adelantar un video en vivo).
     */
    override fun castVideo(device: CastDevice, video: CastVideo) {
        val (renderer, host) = renderers[device.id] ?: return
        connectJob?.cancel()
        if (active != null) disconnect()
        // La página para el navegador que seguía esperando: si la abrían después, se mezclaba con el video.
        stopBrowser()
        stopVideo()
        videoState.value = VideoCastStatus(device, video, positionMs = video.startMs)
        diagnostics.event(AREA, "video ${video.height}p${video.fps} a ${device.model ?: "aparato"}")
        videoJob = scope.launch {
            try {
                awaitClosing()
                withContext(Dispatchers.IO) {
                    val server = CastServer(newSource = media::castDataSource).also { it.start(bindAddress(host)) }
                    // Se detuvo mientras arrancaba: nadie más lo cerraría.
                    if (!isActive) server.stop()
                    ensureActive()
                    videoServer = server
                    videoTarget = VideoTarget(renderer, host, video)
                    sendVideo(video.startMs)
                }
                locks.hold()
                pollVideo()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Faults.note(ErrorCode.CAST_VIDEO, e)
                diagnostics.event(AREA, "el aparato no aceptó el video")
                videoState.update { it?.copy(failed = true, playing = false) }
            }
        }
    }

    /** Publica el video desde [startMs] y se lo manda al aparato (en el hilo de red). */
    private fun sendVideo(startMs: Long) {
        val target = videoTarget ?: return
        val server = videoServer ?: return
        val clip = target.video
        val entry = CastServer.Entry(TS_MIME, live = { seekMs, out -> videoSource.stream(clip, startMs + seekMs, out) }) {
            DataSpec.Builder().setUri(Uri.EMPTY).build()
        }
        val url = server.publish(target.host, entry, "ts")
        val didl = DlnaRenderer.didl(
            url = url,
            mime = TS_MIME,
            title = clip.title,
            artist = clip.channel,
            album = null,
            artworkUrl = clip.thumbnailUrl,
            durationMs = (clip.durationMs - startMs).coerceAtLeast(0),
            video = true,
        )
        target.renderer.setUri(url, didl)
        target.renderer.play()
        target.offsetMs = startMs
    }

    /** Cada segundo: si se está reproduciendo y en qué momento va (lo que dice el aparato + desde dónde se mandó). */
    private suspend fun pollVideo() {
        var misses = 0
        while (videoState.value != null) {
            delay(VIDEO_POLL_MS)
            val target = videoTarget ?: return
            try {
                val (transport, position) = withContext(Dispatchers.IO) { target.renderer.transportState() to target.renderer.position() }
                misses = 0
                val playing = transport == "PLAYING" || transport == "TRANSITIONING"
                videoState.update { it?.copy(playing = playing, positionMs = target.offsetMs + position.positionMs, failed = false) }
            } catch (e: IOException) {
                if (++misses == VIDEO_MAX_MISSES) Faults.note(ErrorCode.CAST_VIDEO, e)
                if (misses >= VIDEO_MAX_MISSES) videoState.update { it?.copy(failed = true, playing = false) }
            }
        }
    }

    override fun toggleVideo() {
        val target = videoTarget ?: return
        val playing = videoState.value?.playing == true
        videoState.update { it?.copy(playing = !playing) }
        scope.launch(Dispatchers.IO) {
            try {
                if (playing) target.renderer.pause() else target.renderer.play()
            } catch (e: IOException) {
                Faults.note(ErrorCode.CAST_VIDEO, e)
                videoState.update { it?.copy(failed = true) }
            }
        }
    }

    override fun seekVideo(positionMs: Long) {
        val target = videoTarget ?: return
        val to = positionMs.coerceIn(0, target.video.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        videoState.update { it?.copy(positionMs = to) }
        scope.launch(Dispatchers.IO) {
            try {
                sendVideo(to)
            } catch (e: IOException) {
                Faults.note(ErrorCode.CAST_VIDEO, e)
                videoState.update { it?.copy(failed = true) }
            }
        }
    }

    override fun stopVideo() {
        val target = videoTarget
        val server = videoServer
        val sending = videoJob
        sending?.cancel()
        videoJob = null
        videoTarget = null
        videoServer = null
        if (videoState.value == null && target == null) return
        videoState.value = null
        diagnostics.event(AREA, "video detenido")
        closing = scope.launch(Dispatchers.IO) {
            // Si se estaba mandando, primero termina eso: el "detente" tiene que llegar después.
            sending?.join()
            try {
                target?.renderer?.stop()
            } catch (_: IOException) {
                // El aparato ya no responde: igual se deja de servir.
            }
            server?.stop()
        }
        if (active == null) locks.release()
    }

    /** Espera a que el aparato reciba el "detente" de lo anterior (sin quedarse colgado si no responde). */
    private suspend fun awaitClosing() {
        withTimeoutOrNull(CLOSING_WAIT_MS) { closing?.join() }
    }

    private fun disconnect(error: CastError?) {
        // Cancelar mientras conecta: antes seguía y la música se iba al aparato igual.
        connectJob?.cancel()
        val player = active ?: run {
            stopBrowser()
            state.update { it.copy(connecting = null, error = error ?: it.error) }
            return
        }
        active = null
        browser?.queueJob?.cancel()
        browser = null
        diagnostics.event(AREA, "desconectado${error?.let { " por $it" }.orEmpty()}")
        val (positionMs, _) = player.finish()
        closing = player.stopping
        val local = local
        if (local != null) {
            session?.player = local
            hooks?.onPlayerChanged?.invoke(local)
            // Sigue en el teléfono donde iba, en pausa: que no suene de golpe por la bocina.
            local.seekTo(local.currentMediaItemIndex, positionMs)
            local.playWhenReady = false
            local.prepare()
        }
        server?.stop()
        server = null
        File(context.cacheDir, WAV_DIR).deleteRecursively()
        File(context.cacheDir, ART_DIR).deleteRecursively()
        locks.release()
        state.update { it.copy(connected = null, connecting = null, error = error, browserAddress = null) }
    }

    /**
     * La IP del teléfono con la que se llegó al aparato. Es literal (no consulta DNS). Solo IPv4: DLNA lo es en la
     * práctica y la dirección que se publica no lleva corchetes de IPv6. Si no sirve, el aparato no se puede usar.
     */
    private fun bindAddress(host: String): InetAddress {
        if (host.isBlank()) throw IOException("Sin dirección local")
        return InetAddress.getByName(host) as? Inet4Address ?: throw IOException("Dirección local no IPv4: $host")
    }

    /**
     * Para el registro de diagnóstico (la Xbox no muestra nombre ni portada, 29/11): qué formatos acepta y, cuando ya
     * suena, si se quedó con los datos de la canción. Solo "sí"/"no": nunca el nombre de lo que se escucha.
     */
    private suspend fun logWhatDeviceGot(renderer: DlnaRenderer) {
        try {
            val formats = renderer.sinkFormats()
            diagnostics.event(AREA, "formatos que acepta: ${formats.take(MAX_FORMATS).joinToString().ifEmpty { "no lo dice" }}")
            delay(METADATA_CHECK_MS)
            val got = renderer.currentMetadata()
            val fields = listOf("dc:title" to "título", "upnp:artist" to "artista", "upnp:albumArtURI" to "portada")
                .joinToString { (tag, label) -> "$label ${if ("<$tag" in got) "sí" else "no"}" }
            diagnostics.event(AREA, if (got.isBlank()) "el aparato no devolvió los datos de la canción" else "el aparato tiene: $fields")
        } catch (e: IOException) {
            diagnostics.event(AREA, "no se pudo preguntar al aparato qué recibió: ${e.message}")
        }
    }

    /**
     * Publica la canción y arma lo que se le manda al aparato (dirección y datos para su pantalla). A la Xbox
     * ([alwaysWav]) y a cualquiera cuando no hay un formato que entienda, va convertida a WAV en el teléfono.
     */
    private suspend fun publish(
        server: CastServer,
        host: String,
        item: MediaItem,
        ahead: Boolean,
        alwaysWav: Boolean,
    ): Pair<String, String> {
        val original = original(item, ahead && !alwaysWav)
        val meta = item.mediaMetadata
        // Antes que el WAV: la portada va también dentro del archivo (la Xbox muestra lo que trae el archivo).
        val covers = covers(meta.artworkUri?.toString())
        val entry = if (alwaysWav || !playableMime(original.mime)) converted(original, item, covers) else original
        diagnostics.event(AREA, "canción ${original.mime} → ${entry.mime}${if (ahead) " (la siguiente)" else ""}")
        val url = server.publish(host, entry, extensionFor(entry.mime))
        val didl = DlnaRenderer.didl(
            url = url,
            mime = entry.mime,
            title = meta.title?.toString().orEmpty(),
            artist = meta.artist?.toString().orEmpty(),
            album = meta.albumTitle?.toString(),
            artworkUrl = covers?.small?.let { publishCover(server, host, it, ArtworkSizes.SMALL_PROFILE) },
            durationMs = meta.durationMs,
            largeArtworkUrl = covers?.large?.let { publishCover(server, host, it, ArtworkSizes.LARGE_PROFILE) },
        )
        diagnostics.event(AREA, "portada ${if (covers == null) "no" else "sí"}")
        return url to didl
    }

    /**
     * La portada en las dos medidas de DLNA, hechas en el teléfono (JPEG de verdad, 160 y 640 px) y servidas por la red de
     * la casa en HTTP. Antes se mandaba la imagen original (de cualquier tamaño, a veces PNG o WebP) anunciada como
     * miniatura de 160 px, y la Xbox la descartaba. null si no hay portada o no se pudo leer.
     */
    private fun covers(artworkUri: String?): ArtworkSizes.Covers? {
        val uri = artworkUri?.takeIf { it.startsWith("http") || it.startsWith("content") || it.startsWith("file") } ?: return null
        val dir = File(context.cacheDir, ART_DIR).apply { mkdirs() }
        return try {
            ArtworkSizes.make(readAll(uri), dir, uri.hashCode().toUInt().toString(RADIX))
        } catch (e: IOException) {
            Faults.note(ErrorCode.CAST_FILES, e)
            null
        }
    }

    private fun publishCover(server: CastServer, host: String, file: File, profile: String): String {
        val entry = CastServer.Entry(ART_MIME, imageProfile = profile) { position ->
            DataSpec.Builder().setUri(Uri.fromFile(file)).setPosition(position).build()
        }
        return server.publish(host, entry, "jpg")
    }

    /** La imagen entera (de internet, del teléfono o de la caché), con el mismo lector del reproductor. */
    private fun readAll(uri: String): ByteArray {
        val source = media.castDataSource()
        try {
            source.open(DataSpec.Builder().setUri(uri).build())
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(WARM_BUFFER)
            var read = source.read(buffer, 0, buffer.size)
            while (read != C.RESULT_END_OF_INPUT) {
                if (read > 0) out.write(buffer, 0, read)
                if (out.size() > MAX_COVER_BYTES) throw IOException("Portada demasiado grande")
                read = source.read(buffer, 0, buffer.size)
            }
            return out.toByteArray()
        } finally {
            try {
                source.close()
            } catch (_: IOException) {
                // Nada más que cerrar.
            }
        }
    }

    /** La canción tal como está: en línea (la mejor versión que entienden casi todos los aparatos) o del teléfono. */
    private suspend fun original(item: MediaItem, warm: Boolean): CastServer.Entry {
        val uri = (item.localConfiguration?.uri ?: item.requestMetadata.mediaUri)?.toString() ?: throw IOException("Sin dirección")
        val remote = RemoteTrack.parseUri(uri)
        return if (remote != null) {
            val resolved = resolver.resolveFor(remote.first, remote.second, ::playableOnDevice)
            CastServer.Entry(cleanMime(resolved.candidate.mimeType)) { position -> media.castSpec(uri, resolved, position) }
                // En paralelo: si la red va lenta, el cambio de canción no espera a que termine de bajar.
                .also { entry -> if (warm && !resolved.isOffline) scope.launch(Dispatchers.IO) { warmUp(entry) } }
        } else {
            val mime = context.contentResolver.getType(uri.toUri()) ?: mimeFromName(uri)
            CastServer.Entry(cleanMime(mime)) { position -> DataSpec.Builder().setUri(uri).setPosition(position).build() }
        }
    }

    /**
     * La canción convertida a WAV (ver [WavTranscode]); empieza a convertirse ya, también la siguiente. Se guardan las
     * últimas en la caché y se borran al dejar de transmitir.
     */
    private fun converted(original: CastServer.Entry, item: MediaItem, covers: ArtworkSizes.Covers?): CastServer.Entry {
        val dir = File(context.cacheDir, WAV_DIR).apply { mkdirs() }
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP_WAV)?.forEach { it.delete() }
        val meta = item.mediaMetadata
        val tags = WavFormat.Tags(
            title = meta.title?.toString().orEmpty(),
            artist = meta.artist?.toString().orEmpty(),
            album = meta.albumTitle?.toString().orEmpty(),
            cover = covers?.large?.let { file -> runCatching { file.readBytes() }.getOrNull() },
        )
        val wav = WavTranscode(dir, meta.durationMs ?: 0L, tags) { target -> download(original, target) }
        wav.start(Dispatchers.IO.asExecutor())
        return CastServer.Entry(WAV_MIME, converted = wav, spec = original.spec)
    }

    /** Baja la canción entera (con el mismo lector del reproductor: caché, planes de respaldo) para convertirla. */
    private fun download(entry: CastServer.Entry, target: File) {
        val source = media.castDataSource()
        try {
            source.open(entry.spec(0))
            target.outputStream().use { out ->
                val buffer = ByteArray(WARM_BUFFER)
                var read = source.read(buffer, 0, buffer.size)
                while (read != C.RESULT_END_OF_INPUT) {
                    if (read > 0) out.write(buffer, 0, read)
                    read = source.read(buffer, 0, buffer.size)
                }
            }
        } finally {
            try {
                source.close()
            } catch (e: IOException) {
                // Nada más que cerrar.
                Faults.note(ErrorCode.CAST_FILES, e)
            }
        }
    }

    /**
     * El comienzo de la siguiente canción en línea se baja a la caché mientras suena la actual: cuando el aparato la
     * pida, el teléfono ya la tiene y empieza al instante.
     */
    private fun warmUp(entry: CastServer.Entry) {
        val source = media.castDataSource()
        try {
            source.open(entry.spec(0))
            val buffer = ByteArray(WARM_BUFFER)
            var read = 0L
            var n = 0
            while (read < WARM_BYTES && n >= 0) {
                n = source.read(buffer, 0, buffer.size)
                if (n > 0) read += n
            }
        } catch (e: IOException) {
            // Si falla ahora, se baja cuando el aparato la pida.
            Faults.note(ErrorCode.CAST_FILES, e)
        } catch (
            // Va en segundo plano: un error aquí no debe cerrar la app.
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            // Igual: se baja cuando el aparato la pida.
            Faults.note(ErrorCode.CAST_FILES, e)
        } finally {
            try {
                source.close()
            } catch (_: IOException) {
                // Nada más que cerrar.
            }
        }
    }

    private fun localNetworkAllowed(): Boolean = Build.VERSION.SDK_INT < LOCAL_NETWORK_SDK ||
        ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED

    private fun onWifi(): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    internal companion object {
        private const val PREFS = "cast"

        /** Puerto fijo para la página del navegador (si está ocupado, otro cualquiera). */
        private const val BROWSER_PORT = 8765
        private const val UPCOMING = 4
        private const val QUEUE_REFRESH_MS = 2_000L
        private const val LAST_ID = "last_id"
        private const val LAST_LOCATION = "last_location"

        /** ~30 s de audio a 256 kbps: suficiente para que arranque sin esperar. */
        private const val WARM_BYTES = 1024L * 1024
        private const val WARM_BUFFER = 64 * 1024

        /** Lo que reproducen casi todos los aparatos DLNA; Opus/WebM casi ninguno. */
        fun playableOnDevice(candidate: StreamCandidate): Boolean = playableMime(candidate.mimeType)

        fun playableMime(mime: String?): Boolean {
            val type = mime?.lowercase() ?: return false
            return listOf("mp4", "m4a", "aac", "mpeg", "mp3", "flac", "wav").any { it in type } && "webm" !in type && "opus" !in type
        }

        /**
         * La Xbox (y Windows como receptor "Reproducir en") no abre el AAC de YouTube (MP4 fragmentado) ni Opus: a esos se
         * les manda WAV siempre. Se reconocen por el nombre o el modelo que anuncian.
         */
        fun needsWav(device: CastDevice): Boolean =
            listOfNotNull(device.name, device.model).any { text -> WAV_DEVICES.any { text.contains(it, ignoreCase = true) } }

        private const val AREA = "transmitir"
        private const val TS_MIME = "video/mp2t"
        private const val ART_MIME = "image/jpeg"
        private const val VIDEO_POLL_MS = 1_000L

        /** Formatos que se anotan (la lista de algunos aparatos trae decenas). */
        private const val MAX_FORMATS = 12

        /** Cuánto se espera, ya mandada la canción, para preguntarle al aparato qué datos tiene. */
        private const val METADATA_CHECK_MS = 8_000L
        private const val VIDEO_MAX_MISSES = 5

        /** Lo que tarda como mucho un aparato en aceptar "detente" (las conexiones se cortan a los 5 s). */
        private const val CLOSING_WAIT_MS = 6_000L
        private val WAV_DEVICES = listOf("xbox", "windows media player", "windows media")
        private const val WAV_MIME = "audio/wav"
        private const val WAV_DIR = "cast-wav"
        private const val ART_DIR = "cast-art"

        /** Una portada de más de 8 MB no es una portada. */
        private const val MAX_COVER_BYTES = 8 * 1024 * 1024
        private const val RADIX = 36

        /** Conversiones que se guardan (la que suena, la siguiente y un par por si se regresa). */
        private const val KEEP_WAV = 4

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
