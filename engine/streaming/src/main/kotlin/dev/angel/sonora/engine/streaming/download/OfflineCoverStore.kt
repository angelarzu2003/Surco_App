package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.model.ArtworkUrls
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OfflineCovers
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Guarda en [directory] la portada de cada canción descargada, también de las que se bajaron antes de que esto existiera.
 * Antes solo quedaba su dirección y sin red dependía de que la imagen siguiera en la caché: algunas salían vacías. Lo que
 * falla se vuelve a pedir cuando cambian la red o las descargas. Al quitar una descarga se borra su portada.
 */
class OfflineCoverStore(
    private val directory: File,
    private val client: OkHttpClient,
    private val downloads: DownloadStore,
    private val network: NetworkStatus,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    private val missing: MissingCoverFinder,
) : OfflineCovers {

    /** Los archivos que hay, en memoria: [file] se pregunta al dibujar cada portada. */
    private val saved = ConcurrentHashMap.newKeySet<String>()
    private var job: Job? = null

    override fun file(url: String): File? {
        if (saved.isEmpty()) return null
        val name = ArtworkUrls.key(url)?.let(::nameOf) ?: return null
        return if (name in saved) File(directory, name) else null
    }

    @OptIn(FlowPreview::class)
    fun start() {
        if (job != null) return
        job = scope.launch {
            loadSaved()
            val covers = downloads.observeAll()
                .map { all -> all.mapNotNullTo(LinkedHashSet()) { it.track.artworkUri } }
                .distinctUntilChanged()
            combine(covers, allowed(), ::Pair)
                .distinctUntilChanged()
                .debounce(SETTLE_MS)
                .conflate()
                .keepTrying(ErrorCode.DOWNLOAD_UPKEEP)
                .collect { (urls, canFetch) -> sync(urls, canFetch) }
        }
        scope.launch {
            // Al encontrarla cambia la lista de descargas, y con eso se guarda como las demás.
            downloads.observeAll()
                .map { all -> all.map { it.track }.filter { it.isRemote && it.artworkUri == null } }
                .distinctUntilChanged()
                .combine(allowed(), ::Pair)
                .distinctUntilChanged()
                .debounce(SETTLE_MS)
                .conflate()
                .keepTrying(ErrorCode.DOWNLOAD_UPKEEP)
                .collect { (songs, canFetch) -> if (canFetch) missing.find(songs) }
        }
    }

    private fun allowed(): Flow<Boolean> {
        val wifiOnly = settings.settings.map { it.streaming.downloadOnWifiOnly }.distinctUntilChanged()
        return combine(network.canStream, network.isMetered, wifiOnly) { online, metered, onlyWifi -> online && !(metered && onlyWifi) }
            .distinctUntilChanged()
    }

    internal fun loadSaved() {
        directory.listFiles().orEmpty().forEach { if (it.name.endsWith(PARTIAL)) it.delete() else saved += it.name }
    }

    internal fun sync(urls: Set<String>, canFetch: Boolean) {
        val wanted = urls.mapNotNull { url -> ArtworkUrls.key(url)?.let { nameOf(it) to url } }.toMap()
        (saved - wanted.keys).forEach { name ->
            saved -= name
            File(directory, name).delete()
        }
        if (!canFetch) return
        for ((name, url) in wanted) {
            if (!network.canStream.value) return
            if (name !in saved && fetch(url, name)) saved += name
        }
    }

    /** La más grande que exista, pero no mayor que [SIDE_PX]: alcanza para verla sin red y pesa unas decenas de KB. */
    private fun fetch(url: String, name: String): Boolean =
        ArtworkUrls.candidates(url).any { candidate -> save(ArtworkUrls.sized(candidate, SIDE_PX) ?: candidate, name) }

    private fun save(url: String, name: String): Boolean {
        val partial = File(directory, name + PARTIAL)
        return try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return false
                directory.mkdirs()
                partial.outputStream().use { response.body.byteStream().copyTo(it) }
            }
            partial.length() > 0 && partial.renameTo(File(directory, name))
        } catch (
            // Sin red o sin espacio: se intenta otra vez más adelante.
            e: IOException,
        ) {
            Faults.note(ErrorCode.DOWNLOAD_COVER, e)
            partial.delete()
            false
        }
    }

    private fun nameOf(key: String): String =
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val SIDE_PX = 480
        const val PARTIAL = ".parte"
        const val SETTLE_MS = 2_000L
    }
}
