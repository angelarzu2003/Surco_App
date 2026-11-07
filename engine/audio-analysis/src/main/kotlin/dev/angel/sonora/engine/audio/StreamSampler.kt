package dev.angel.sonora.engine.audio

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.streaming.StreamResolver
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Baja el comienzo de una canción en línea (≈45 s, con un pedido de rango) para analizarla sin descargarla entera
 * (plan: "para pistas en línea se analiza el stream la primera vez que suena"). El archivo vive en la caché y se
 * borra al terminar.
 */
class StreamSampler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val resolver: StreamResolver,
    private val client: OkHttpClient,
) {

    /** Muestra lista para analizar, o null si la canción no es en línea. */
    suspend fun sample(track: Track): Sample? = withContext(Dispatchers.IO) {
        val (source, id) = RemoteTrack.parseUri(track.uri) ?: return@withContext null
        val candidate = resolver.resolve(source, id).candidate
        // Plan 0 (ya descargada) entrega un archivo local: se usa tal cual.
        if (candidate.url.startsWith(
                "file:",
            )
        ) {
            return@withContext Sample(File(candidate.url.removePrefix("file://")), candidate, temporary = false)
        }
        val file = File(File(context.cacheDir, DIR).apply { mkdirs() }, "${track.id.value}.${extensionOf(candidate)}")
        val request = Request.Builder().url(candidate.url)
            .header("Range", "bytes=0-${bytesFor(candidate) - 1}")
            .apply { candidate.headers.forEach { (k, v) -> header(k, v) } }
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body.byteStream().use { input ->
                    file.outputStream().use { output -> copyLimited(input, output, bytesFor(candidate)) }
                }
            }
        } catch (e: IOException) {
            // Una muestra a medias (sin red, 403) no se queda ocupando lugar en la caché.
            file.delete()
            throw e
        }
        Sample(file, candidate, temporary = true)
    }

    class Sample(val file: File, val candidate: StreamCandidate, private val temporary: Boolean) : AutoCloseable {
        val extension: String? get() = NativeAudioAnalyzer.extensionFor(candidate.mimeType)

        override fun close() {
            if (temporary) file.delete()
        }
    }

    private fun copyLimited(input: java.io.InputStream, output: java.io.OutputStream, limit: Long) {
        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (total < limit) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), limit - total).toInt())
            if (read < 0) break
            output.write(buffer, 0, read)
            total += read
        }
    }

    internal companion object {
        private const val DIR = "analysis"
        private const val BUFFER_BYTES = 64 * 1024
        private const val SAMPLE_SECONDS = 45L
        private const val BYTES_PER_KBIT = 125L
        private const val DEFAULT_KBPS = 256L
        private const val MAX_BYTES = 4L * 1024 * 1024

        /** Bytes de ~45 s al bitrate del formato (tope de 4 MB por si el bitrate viene mal). */
        fun bytesFor(candidate: StreamCandidate): Long =
            ((candidate.bitrateKbps?.toLong() ?: DEFAULT_KBPS) * BYTES_PER_KBIT * SAMPLE_SECONDS).coerceAtMost(MAX_BYTES)

        fun extensionOf(candidate: StreamCandidate): String = NativeAudioAnalyzer.extensionFor(candidate.mimeType) ?: "bin"
    }
}
