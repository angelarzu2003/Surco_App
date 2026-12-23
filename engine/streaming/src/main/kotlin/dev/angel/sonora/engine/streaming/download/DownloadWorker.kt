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
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.streaming.DownloadSpace
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.RangedReply
import dev.angel.sonora.core.domain.streaming.RangedTransfer
import dev.angel.sonora.core.security.DownloadCipher
import dev.angel.sonora.engine.streaming.chain.NoStreamException
import dev.angel.sonora.engine.streaming.chain.StreamChain
import dev.angel.sonora.engine.streaming.chain.toRemote
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.net.await
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider
import java.io.File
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
    private val formatChanges: FormatChanges,
    private val flacMusicFinder: FlacMusicFinderProvider,
) : CoroutineWorker(context, params) {

    private var lastProvider: ProviderId? = null

    /** La descarga anterior (se eligió otro formato): sigue lista y con su archivo hasta que la nueva esté completa. */
    private var previous: DownloadedFile? = null

    override suspend fun doWork(): Result {
        val id = TrackId(inputData.getLong(KEY_TRACK_ID, -1))
        val track = library.getTracks(listOf(id)).firstOrNull()
        if (track == null || !track.isRemote) {
            store.delete(id)
            return Result.failure()
        }
        val remote = track.toRemote()
        previous = store.file(id)?.takeIf { File(it.path).isFile }
        return try {
            val file = fetch(track, remote) ?: return Result.failure()
            store.markDone(id, file)
            previous?.path?.takeIf { it != file.path }?.let(files::deleteIfOwned)
            Result.success()
        } catch (e: CancellationException) {
            files.deletePartials(remote.source, remote.sourceId)
            throw e
        } catch (
            // Cualquier otro error (una respuesta rara de una fuente, por ejemplo) también es una descarga fallida: antes
            // solo contaban los de red y archivo, y la canción se quedaba "Bajando" para siempre.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            files.deletePartials(remote.source, remote.sourceId)
            failed(track, e)
        }
    }

    /**
     * Baja la canción. Si YouTube rechaza la dirección que dio un plan (HTTP 403), se pide a los demás, como al
     * reproducir: antes la descarga fallaba a la primera aunque la canción sonara bien. null si no hay espacio.
     */
    private suspend fun fetch(track: Track, remote: RemoteTrack): DownloadedFile? {
        val refused = mutableSetOf<ProviderId>()
        var refusal: HttpStatusException? = null
        while (true) {
            val candidate = choose(remote, refused, refusal)
            val expected =
                candidate.sizeBytes ?: candidate.bitrateKbps?.let { it * BYTES_PER_KBIT_SECOND * track.durationMs / MS_PER_SECOND }
            space.storage().problemFor(expected)?.let { problem ->
                markFailed(track, problem.message)
                return null
            }
            lastProvider = candidate.provider
            markRunning(track.id, candidate.provider, candidate.sizeBytes)
            try {
                return download(track, remote, candidate)
            } catch (e: HttpStatusException) {
                val wanted = inputData.getString(KEY_PREFERRED_MIME)
                if (!OtherPlan.worthAsking(remote.source, candidate.provider, refused, wanted)) throw e
                files.deletePartials(remote.source, remote.sourceId)
                refused += candidate.provider
                refusal = e
            }
        }
    }

    private suspend fun choose(remote: RemoteTrack, refused: Set<ProviderId>, refusal: HttpStatusException?): StreamCandidate {
        val options = try {
            chain.resolveCandidates(remote, background = true, skip = refused).filter { it.url.startsWith("https://") }
        } catch (e: NoStreamException) {
            // Ya no queda quién la dé: el motivo útil es el rechazo, no "ningún plan".
            throw refusal ?: e
        }
        inputData.getString(KEY_PREFERRED_MIME)?.let { wanted ->
            val lacking = OtherPlan.lackingFormat(remote.source, options, wanted)
            if (lacking.isNotEmpty()) preferred(inOtherPlans(remote, refused + lacking, wanted))?.let { return it }
        }
        // Calidad de descarga independiente de la del streaming (Ajustes → Calidad de audio).
        return preferred(options) ?: CandidateSelector.pick(options, settings.get().downloadQuality, network.isMetered.value)
            ?: throw IOException("Sin audio descargable")
    }

    /** El formato elegido, en los demás planes de YouTube: "YouTube directo" va primero y solo da AAC, no Opus. */
    private suspend fun inOtherPlans(remote: RemoteTrack, skip: Set<ProviderId>, wanted: String): List<StreamCandidate> = try {
        chain.resolveCandidates(remote, background = true, skip = skip)
            .filter { it.url.startsWith("https://") && it.provider.source == remote.source && it.mimeType == wanted }
    } catch (_: NoStreamException) {
        // Nadie más lo da: se baja el mejor de los que sí hay, como siempre.
        emptyList()
    }

    private suspend fun markRunning(id: TrackId, provider: ProviderId, totalBytes: Long?) {
        if (previous == null) store.markRunning(id, provider, totalBytes)
    }

    private suspend fun markFailed(track: Track, message: String?) {
        // Con la descarga anterior todavía ahí no hay nada fallido que enseñar en la lista: se avisa que sigue la de antes.
        if (previous == null) store.markFailed(track.id, message) else formatChanges.failed(track.title)
    }

    private suspend fun failed(track: Track, e: Exception): Result {
        if (e is RejectedFileException) lastProvider?.let { chain.reportBadContent(it, e.message.orEmpty()) }
        if (runAttemptCount + 1 < MAX_ATTEMPTS && e !is HttpStatusException && e !is NoSpaceException) return Result.retry()
        markFailed(track, if (e is IOException) e.message?.take(MAX_ERROR_LENGTH) else e.javaClass.simpleName)
        return Result.failure()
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
        val directory = files.current().also { writingTo = it }
        val partial = files.partial(remote.source, remote.sourceId, directory)
        val encrypt = settings.get().encryptDownloads && !files.isShared(directory)
        val written = withContext(Dispatchers.IO) {
            val file = partial.outputStream()
            // Cifrado al escribir (los bloques llegan en orden): el audio nunca queda en claro en el disco.
            val sink = if (encrypt) cipher.encrypting(file, DownloadFiles.baseName(remote.source, remote.sourceId)) else file
            sink.use { output ->
                if (candidate.provider == ProviderId.OWNED_FLAC && flacMusicFinder.isFinderTrack(remote.sourceId)) {
                    var lastReported = 0L
                    val result = flacMusicFinder.downloadUrl(candidate.url, output, config.maxDownloadBytes) { bytes ->
                        if (bytes - lastReported >= PROGRESS_STEP_BYTES) {
                            store.updateProgress(track.id, bytes)
                            lastReported = bytes
                        }
                    }
                    store.updateProgress(track.id, result.bytesWritten)
                    result.bytesWritten
                } else {
                    downloadInChunks(candidate, output, track)
                }
            }
        }
        if (AudioContent.isTooSmall(written, track.durationMs)) throw RejectedFileException("El archivo no es la canción completa")
        val mime = candidate.mimeType
        val target = files.target(remote.source, remote.sourceId, mime, encrypted = encrypt, directory = directory)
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
     * petición larga. [RangedTransfer] continúa tras una falla de red y comprueba que el archivo quedó completo.
     */
    private suspend fun downloadInChunks(candidate: StreamCandidate, sink: OutputStream, track: Track): Long = RangedTransfer(
        chunkBytes = CHUNK_BYTES,
        expectedBytes = candidate.sizeBytes,
        canResume = { it !is HttpStatusException && it !is NoSpaceException && it !is RejectedFileException },
    ).copyTo(
        sink = sink,
        open = { start, end -> openChunk(candidate, start, end) },
        onTotal = { total -> if (total != candidate.sizeBytes) markRunning(track.id, candidate.provider, total) },
        write = { input, out, offset -> copy(input, out, track.id, offset) },
    )

    private suspend fun openChunk(candidate: StreamCandidate, start: Long, end: Long): RangedReply {
        val request = Request.Builder()
            .url(candidate.url)
            .apply { candidate.headers.forEach { (k, v) -> header(k, v) } }
            .header("Range", "bytes=$start-$end")
            .build()
        val response = downloadClient.newCall(request).await()
        try {
            if (response.code !in ACCEPTED_CODES) throw HttpStatusException(response.code, "HTTP ${response.code}")
            checkResponse(response, candidate.sizeBytes)
        } catch (e: IOException) {
            response.close()
            throw e
        }
        return RangedReply(
            code = response.code,
            contentRange = response.header("Content-Range"),
            contentLength = response.body.contentLength(),
            body = response.body.byteStream(),
        )
    }

    /** Solo audio y de tamaño razonable: una página de error o un archivo enorme no se guardan como canción. */
    private fun checkResponse(response: okhttp3.Response, announced: Long?) {
        if (response.code != HTTP_OK && response.code != HTTP_PARTIAL) return
        // El tamaño del servidor antes que el anunciado por la fuente, que puede ser aproximado.
        val total = response.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: announced
        val type = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        if (type != null && !type.startsWith("audio/") && type !in ALLOWED_TYPES) throw RejectedFileException("Tipo no permitido: $type")
        if (total != null && total > config.maxDownloadBytes) throw RejectedFileException("Archivo demasiado grande")
    }

    /** Antes de escribir nada: una página de error no llega al archivo aunque el servidor diga que es audio. */
    private fun checkIsAudio(buffer: ByteArray, read: Int) {
        val head = buffer.copyOf(minOf(read, AudioContent.HEAD_BYTES))
        if (AudioContent.isClearlyNotAudio(head)) throw RejectedFileException("El archivo no es audio")
    }

    /** La carpeta donde se escribe esta descarga (privada o `Surco/`): ahí se mira el espacio, no siempre en la privada. */
    @Volatile private var writingTo: File? = null

    private suspend fun copy(input: InputStream, sink: OutputStream, id: TrackId, offset: Long): Long {
        var written = 0L
        var reported = 0L
        input.use { source ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = source.read(buffer)
                if (read < 0) break
                if (offset == 0L && written == 0L) checkIsAudio(buffer, read)
                sink.write(buffer, 0, read)
                written += read
                if (offset + written > config.maxDownloadBytes) throw RejectedFileException("Archivo demasiado grande")
                if (written - reported >= PROGRESS_STEP_BYTES) {
                    // Otra app pudo llenar el teléfono mientras baja: se corta antes de quedarse sin espacio.
                    if (!files.reserve(writingTo ?: files.directory, config.downloadReserveBytes)) throw NoSpaceException()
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
        private val ACCEPTED_CODES = setOf(HTTP_OK, HTTP_PARTIAL, HTTP_RANGE_NOT_SATISFIABLE)

        /** YouTube sirve audio WebM como "video/webm" en algunos itags; octet-stream es genérico. */
        private val ALLOWED_TYPES = setOf("application/octet-stream", "video/webm", "video/mp4", "binary/octet-stream")
    }
}

/** El teléfono llegó a la reserva de espacio libre: no tiene sentido reintentar. */
private class NoSpaceException : IOException(DownloadSpaceProblem.LOW_SPACE.message)

/** La respuesta no es una canción que se pueda guardar: pedirla otra vez dentro de la misma descarga no la cambia. */
private class RejectedFileException(message: String) : IOException(message)

/** Se guarda como motivo del fallo (lo muestra Descargas). */
private val DownloadSpaceProblem.message: String
    get() = when (this) {
        DownloadSpaceProblem.LIMIT_REACHED -> "Límite de descargas alcanzado"
        DownloadSpaceProblem.LOW_SPACE -> "Poco espacio libre en el teléfono"
    }
