package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.net.await
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.Request

/** Busca la misma grabación sin pérdida. Nunca lanza por la red: si no la encuentra o tarda, null. */
fun interface LosslessSource {
    /** [toDownload]: solo si el artista o la licencia permiten guardar el archivo. */
    suspend fun find(track: RemoteTrack, toDownload: Boolean): StreamCandidate?
}

/**
 * FLAC en los catálogos abiertos (Jamendo e Internet Archive). Dos filtros: que sea la misma grabación
 * ([TrackMatcher.sameRecording]) y que el archivo sea FLAC de verdad, leyendo su comienzo ([FlacHeader]); la etiqueta del
 * catálogo no basta. No pasa por [ProviderHealth]: casi nunca está la canción y eso no es un fallo de la fuente.
 */
class OpenLosslessSource @Inject constructor(
    private val providers: Set<@JvmSuppressWildcards SourceProvider>,
    private val settings: CurrentSettings,
    private val policy: SourcePolicySource,
    private val config: ResilienceConfig,
    private val client: OkHttpClient,
) : LosslessSource {

    override suspend fun find(track: RemoteTrack, toDownload: Boolean): StreamCandidate? {
        if (CATALOGS.any { it.source == track.source } || track.title.isBlank() || track.artist.isBlank()) return null
        val current = settings.get()
        val enabled = CATALOGS.mapNotNull { id -> providers.firstOrNull { it.id == id } }
            .filter { it.isEnabled(current) && policy.current.allowsProvider(it.id) }
        return coroutineScope {
            enabled.map { provider -> async { withTimeoutOrNull(LIMIT) { findIn(provider, track, toDownload) } } }
                .firstNotNullOfOrNull { it.await() }
        }
    }

    private suspend fun findIn(provider: SourceProvider, track: RemoteTrack, toDownload: Boolean): StreamCandidate? = try {
        val current = settings.get()
        val title = TrackMatcher.normalize(track.title)
        val artist = TrackMatcher.channelArtist(track.artist)
        val query = if (title.startsWith("$artist ")) title else "$artist $title"
        provider.search(query, SEARCH_LIMIT)
            .filter { TrackMatcher.sameRecording(track, it, config.fallbackDurationTolerance.inWholeMilliseconds) }
            .filter { !toDownload || it.downloadable }
            .flatMap { provider.resolve(it) }
            .filter { it.mimeType == MIME_FLAC && UrlPolicy.allows(it.provider, it.url, current, policy.current) }
            .firstNotNullOfOrNull { verified(it) }
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }

    private suspend fun verified(candidate: StreamCandidate): StreamCandidate? {
        val request = Request.Builder().url(candidate.url).header("Range", "bytes=0-${FlacHeader.BYTES - 1}").build()
        val header = client.newCall(request).await().use { response ->
            if (response.isSuccessful) withContext(Dispatchers.IO) { readHeader(response.body.source()) } else null
        }
        return header?.let { candidate.copy(bitDepth = it.bitDepth, sampleRateHz = it.sampleRateHz) }
    }

    private fun readHeader(source: okio.BufferedSource): FlacHeader? {
        val size = FlacHeader.BYTES.toLong()
        return if (source.request(size)) FlacHeader.parse(source.readByteArray(size)) else null
    }

    private companion object {
        val CATALOGS = listOf(ProviderId.JAMENDO, ProviderId.ARCHIVE)
        val LIMIT = 15.seconds
        const val SEARCH_LIMIT = 20
        const val MIME_FLAC = "audio/flac"
    }
}

/** Lo que dice el comienzo de un archivo FLAC (bloque STREAMINFO). */
internal data class FlacHeader(val sampleRateHz: Int, val bitDepth: Int) {
    companion object {
        const val BYTES = 42
        private const val MAGIC = "fLaC"

        /** Frecuencia (20 bits), canales − 1 (3) y bits − 1 (5) ocupan 4 bytes desde el 18. */
        private const val RATE_OFFSET = 18
        private const val RATE_SHIFT = 12
        private const val BITS_SHIFT = 4
        private const val BITS_MASK = 0x1FL
        private const val BYTE_MASK = 0xFFL

        fun parse(bytes: ByteArray): FlacHeader? {
            if (bytes.size < BYTES || String(bytes, 0, MAGIC.length, Charsets.ISO_8859_1) != MAGIC) return null
            val packed = (0 until Int.SIZE_BYTES).fold(0L) { value, i ->
                (value shl Byte.SIZE_BITS) or (bytes[RATE_OFFSET + i].toLong() and BYTE_MASK)
            }
            val rate = (packed shr RATE_SHIFT).toInt()
            val bits = ((packed shr BITS_SHIFT) and BITS_MASK).toInt() + 1
            return FlacHeader(rate, bits).takeIf { rate > 0 }
        }
    }
}
