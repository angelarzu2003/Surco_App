package dev.angel.sonora.engine.streaming.download

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.CandidateSelector
import dev.angel.sonora.core.domain.model.DownloadSpaceProblem
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.streaming.DownloadSpace
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.security.DownloadCipher
import dev.angel.sonora.engine.streaming.chain.StreamChain
import dev.angel.sonora.engine.streaming.chain.toRemote
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.net.await
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Descarga una canción en línea con la mejor calidad que ofrezca la cadena. */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val library: LibraryRepository,
    private val store: DownloadStore,
    private val chain: StreamChain,
    private val client: OkHttpClient,
    private val files: DownloadFiles,
    private val config: StreamingConfig,
    private val settings: CurrentSettings,
    private val network: NetworkStatus,
    private val cipher: DownloadCipher,
    private val space: DownloadSpace,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = TrackId(inputData.getLong(KEY_TRACK_ID, -1))
        val track = library.getTracks(listOf(id)).firstOrNull()
        if (track == null || !track.isRemote) {
            store.delete(id)
            return Result.failure()
        }
        val remote = track.toRemote()
        return try {
            val options = chain.resolveCandidates(remote, background = true).filter { it.url.startsWith("https://") }
            // Calidad de descarga independiente de la del streaming (Ajustes → Calidad de audio).
            val candidate = preferred(options) ?: CandidateSelector.pick(options, settings.get().downloadQuality, network.isMetered.value)
                ?: throw IOException("Sin audio descargable")
            val expected =
                candidate.sizeBytes ?: candidate.bitrateKbps?.let { it * BYTES_PER_KBIT_SECOND * track.durationMs / MS_PER_SECOND }
            space.storage().problemFor(expected)?.let { problem ->
                store.markFailed(id, problem.message)
                return Result.failure()
            }
            store.markRunning(id, candidate.provider, candidate.sizeBytes)
            val file = download(track, remote, candidate)
            store.markDone(id, file)
            Result.success()
        } catch (e: CancellationException) {
            files.partial(remote.source, remote.sourceId).delete()
            throw e
        } catch (e: IOException) {
            files.partial(remote.source, remote.sourceId).delete()
            if (runAttemptCount + 1 < MAX_ATTEMPTS && e !is HttpStatusException && e !is NoSpaceException) {
                Result.retry()
            } else {
                store.markFailed(id, e.message?.take(MAX_ERROR_LENGTH))
                Result.failure()
            }
        }
    }

    /**
     * El formato que se eligió en "opciones de calidad": mismo tipo y, entre esos, los bits y el bitrate más cercanos
     * (al volver a pedirlo, YouTube puede reportar 48 en vez de 50 kbps; no por eso se baja el de 160).
     */
    private fun preferred(options: List<StreamCandidate>): StreamCandidate? {
        val mime = inputData.getString(KEY_PREFERRED_MIME) ?: return null
        val kbps = inputData.getInt(KEY_PREFERRED_KBPS, 0)
        val bits = inputData.getInt(KEY_PREFERRED_BITS, 0)
        return options.filter { it.mimeType == mime }
            .minWithOrNull(compareBy<StreamCandidate> { abs((it.bitDepth ?: 0) - bits) }.thenBy { abs((it.bitrateKbps ?: 0) - kbps) })
    }

    /** Para descargar no hay límite total de tiempo (una canción Hi-Res pesa ~80 MB); solo por bloque leído. */
    private val downloadClient: OkHttpClient by lazy {
        client.newBuilder().callTimeout(0, TimeUnit.MILLISECONDS).readTimeout(READ_TIMEOUT_S, TimeUnit.SECONDS).build()
    }

    private suspend fun download(track: Track, remote: RemoteTrack, candidate: StreamCandidate): DownloadedFile {
        val partial = files.partial(remote.source, remote.sourceId)
        val encrypt = settings.get().encryptDownloads
        val written = withContext(Dispatchers.IO) {
            val file = partial.outputStream()
            // Cifrado al escribir (los bloques llegan en orden): el audio nunca queda en claro en el disco.
            val sink = if (encrypt) cipher.encrypting(file, DownloadFiles.baseName(remote.source, remote.sourceId)) else file
            sink.use { downloadInChunks(candidate, it, track) }
        }
        val mime = candidate.mimeType
        val target = files.target(remote.source, remote.sourceId, mime, encrypted = encrypt)
        if (!partial.renameTo(target)) throw IOException("No se pudo guardar la descarga")
        return DownloadedFile(
            path = target.absolutePath,
            mimeType = mime,
            sizeBytes = written,
            bitrateKbps = candidate.bitrateKbps ?: QualityClassifier.estimateBitrateKbps(written, track.durationMs),
            sampleRateHz = candidate.sampleRateHz,
            bitDepth = candidate.bitDepth,
        )
    }

    /**
     * Pide el archivo en bloques con `Range` (como yt-dlp): YouTube limita la velocidad de una sola
     * petición larga, y así una falla de red solo repite un bloque. Si el servidor ignora el rango (200),
     * se lee completo de una vez.
     */
    private suspend fun downloadInChunks(candidate: StreamCandidate, sink: OutputStream, track: Track): Long {
        var written = 0L
        var total = candidate.sizeBytes
        do {
            currentCoroutineContext().ensureActive()
            val chunk = fetchChunk(candidate, written, total, sink, track)
            written += chunk.bytes
            total = chunk.total
        } while (!chunk.finished)
        if (written == 0L) throw IOException("Descarga vacía")
        return written
    }

    private data class Chunk(val bytes: Long, val total: Long?, val finished: Boolean)

    /** Un bloque de [CHUNK_BYTES] desde [start]. Un 200 (sin soporte de rangos) trae el archivo completo. */
    private suspend fun fetchChunk(candidate: StreamCandidate, start: Long, knownTotal: Long?, sink: OutputStream, track: Track): Chunk {
        val request = Request.Builder()
            .url(candidate.url)
            .apply { candidate.headers.forEach { (k, v) -> header(k, v) } }
            .header("Range", "bytes=$start-${start + CHUNK_BYTES - 1}")
            .build()
        return downloadClient.newCall(request).await().use { response ->
            checkResponse(response, knownTotal)
            when (response.code) {
                HTTP_PARTIAL -> {
                    val total = knownTotal ?: response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                    if (knownTotal == null && total != null) store.markRunning(track.id, candidate.provider, total)
                    val bytes = copy(response.body.byteStream(), sink, track.id, start)
                    Chunk(bytes, total, finished = bytes < CHUNK_BYTES || (total != null && start + bytes >= total))
                }

                HTTP_OK -> Chunk(copy(response.body.byteStream(), sink, track.id, start), knownTotal, finished = true)

                HTTP_RANGE_NOT_SATISFIABLE -> Chunk(0, knownTotal, finished = true)

                else -> throw HttpStatusException(response.code, "HTTP ${response.code}")
            }
        }
    }

    /** Solo audio y de tamaño razonable: una página de error o un archivo enorme no se guardan como canción. */
    private fun checkResponse(response: okhttp3.Response, knownTotal: Long?) {
        if (response.code != HTTP_OK && response.code != HTTP_PARTIAL) return
        val total = knownTotal ?: response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
        val type = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        if (type != null && !type.startsWith("audio/") && type !in ALLOWED_TYPES) throw IOException("Tipo no permitido: $type")
        if (total != null && total > config.maxDownloadBytes) throw IOException("Archivo demasiado grande")
    }

    private suspend fun copy(input: InputStream, sink: OutputStream, id: TrackId, offset: Long): Long {
        var written = 0L
        var reported = 0L
        input.use { source ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = source.read(buffer)
                if (read < 0) break
                sink.write(buffer, 0, read)
                written += read
                if (offset + written > config.maxDownloadBytes) throw IOException("Archivo demasiado grande")
                if (written - reported >= PROGRESS_STEP_BYTES) {
                    // Otra app pudo llenar el teléfono mientras baja: se corta antes de quedarse sin espacio.
                    if (files.directory.usableSpace < config.downloadReserveBytes) throw NoSpaceException()
                    store.updateProgress(id, offset + written)
                    reported = written
                }
            }
        }
        store.updateProgress(id, offset + written)
        return written
    }
    companion object {
        const val KEY_TRACK_ID = "trackId"
        const val KEY_PREFERRED_MIME = "preferredMime"
        const val KEY_PREFERRED_KBPS = "preferredKbps"
        const val KEY_PREFERRED_BITS = "preferredBits"
        private const val MAX_ATTEMPTS = 3
        private const val BYTES_PER_KBIT_SECOND = 125L
        private const val MS_PER_SECOND = 1_000L
        private const val BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_STEP_BYTES = 512 * 1024L
        private const val MAX_ERROR_LENGTH = 120
        private const val CHUNK_BYTES = 4L * 1024 * 1024
        private const val READ_TIMEOUT_S = 30L
        private const val HTTP_OK = 200
        private const val HTTP_PARTIAL = 206
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416

        /** YouTube sirve audio WebM como "video/webm" en algunos itags; octet-stream es genérico. */
        private val ALLOWED_TYPES = setOf("application/octet-stream", "video/webm", "video/mp4", "binary/octet-stream")
    }
}

/** El teléfono llegó a la reserva de espacio libre: no tiene sentido reintentar. */
private class NoSpaceException : IOException(DownloadSpaceProblem.LOW_SPACE.message)

/** Se guarda como motivo del fallo (lo muestra Descargas). */
private val DownloadSpaceProblem.message: String
    get() = when (this) {
        DownloadSpaceProblem.LIMIT_REACHED -> "Límite de descargas alcanzado"
        DownloadSpaceProblem.LOW_SPACE -> "Poco espacio libre en el teléfono"
    }
