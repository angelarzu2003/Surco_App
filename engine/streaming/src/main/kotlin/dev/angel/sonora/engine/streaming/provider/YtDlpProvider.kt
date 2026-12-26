package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.net.MS_PER_SECOND
import dev.angel.sonora.engine.streaming.net.PinningInterceptor
import dev.angel.sonora.engine.streaming.net.getJson
import dev.angel.sonora.engine.streaming.net.youtubeExpiryMs
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Plan B. Con la dirección configurada, el servicio `tools/ytdlp-service` corriendo en tu PC, alcanzable por
 * Tailscale con HTTPS (yt-dlp es el extractor que más rápido se actualiza; el servicio se autoactualiza cada día).
 * Sin configurar, servidores públicos de Invidious elegidos solos ([PublicInstances]): el audio pasa por el servidor
 * (`local=true`), así que funciona aunque YouTube bloquee al teléfono.
 */
@Singleton
class YtDlpProvider @Inject constructor(
    baseClient: OkHttpClient,
    private val settings: CurrentSettings,
    private val repository: SettingsRepository,
    private val publicInstances: PublicInstances,
) : SourceProvider {

    /** Cliente sin fijación de certificado para los servidores públicos (cambian y no son del usuario). */
    private val publicClient: OkHttpClient = baseClient

    override val id = ProviderId.YTDLP

    /** Mismo cliente (pool, caché, tiempos) con la fijación de certificado del servicio. */
    private val client: OkHttpClient = baseClient.newBuilder()
        .addNetworkInterceptor(
            PinningInterceptor(
                pins = { runBlocking { settings.get().ytDlpPins } },
                remember = { seen -> runBlocking { repository.updateStreaming { it.copy(ytDlpPins = seen) } } },
            ),
        )
        .build()

    override fun isEnabled(settings: StreamingSettings) = settings.youtubeEnabled

    override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
        if (settings.get().ytDlpUrl.isBlank()) return publicInstances.use(PublicService.INVIDIOUS) { invidiousSearch(it, query, limit) }
        val (base, headers) = endpoint()
        val url = "$base/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "$limit")
            .build()
        return client.getJson(url, YtDlpSearch.serializer(), headers).items.map { it.toRemote() }
    }

    override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> {
        if (settings.get().ytDlpUrl.isBlank()) return publicInstances.use(PublicService.INVIDIOUS) { invidiousResolve(it, track) }
        val (base, headers) = endpoint()
        val url = "$base/v1/resolve".toHttpUrl().newBuilder().addQueryParameter("id", track.sourceId).build()
        val formats = client.getJson(url, YtDlpResolve.serializer(), headers).formats
        if (formats.isEmpty()) throw IOException("yt-dlp no devolvió audio")
        return YouTubeCommon.sortBest(
            formats.map { f ->
                StreamCandidate(
                    provider = id,
                    url = f.url,
                    mimeType = f.mime,
                    bitrateKbps = f.abr?.toInt(),
                    sampleRateHz = f.asr,
                    sizeBytes = f.filesize,
                    expiresAtMs = f.expires?.times(MS_PER_SECOND) ?: youtubeExpiryMs(f.url),
                    headers = f.headers,
                )
            },
        )
    }

    private suspend fun endpoint(): Pair<String, Map<String, String>> {
        val current = settings.get()
        if (current.ytDlpUrl.isBlank()) throw IOException("Falta la dirección del servicio yt-dlp")
        val headers = if (current.ytDlpToken.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer ${current.ytDlpToken}")
        return current.ytDlpUrl to headers
    }

    private suspend fun invidiousSearch(base: String, query: String, limit: Int): List<RemoteTrack> {
        val url = "$base/api/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("type", "video")
            .build()
        return publicClient.getJson(url, ListSerializer(InvidiousVideo.serializer()))
            .filter { it.type == "video" && it.videoId.isNotBlank() && it.lengthSeconds > 0 }
            .take(limit)
            .map { video ->
                RemoteTrack(
                    source = TrackSource.YOUTUBE,
                    sourceId = video.videoId,
                    title = YouTubeCommon.cleanTitle(video.title),
                    artist = YouTubeCommon.cleanArtist(video.author),
                    durationMs = video.lengthSeconds * MS_PER_SECOND,
                    // Las miniaturas de YouTube no dependen del servidor.
                    artworkUrl = "https://i.ytimg.com/vi/${video.videoId}/hqdefault.jpg",
                )
            }
    }

    private suspend fun invidiousResolve(base: String, track: RemoteTrack): List<StreamCandidate> {
        val url = "$base/api/v1/videos/${track.sourceId}".toHttpUrl().newBuilder().addQueryParameter("local", "true").build()
        val audio = publicClient.getJson(url, InvidiousVideoDetails.serializer()).adaptiveFormats
            .filter { it.type.startsWith("audio/") && it.url.isNotBlank() }
            .map { format ->
                // Con local=true la dirección puede venir relativa al servidor.
                val absolute = if (format.url.startsWith("http")) format.url else base + format.url
                val size = format.clen.toLongOrNull()?.takeIf { it > 0 }
                val peakKbps = format.bitrate.toIntOrNull()?.div(BITS_PER_KBIT)?.takeIf { it > 0 }
                StreamCandidate(
                    provider = id,
                    url = absolute,
                    mimeType = format.type,
                    // El servidor dice el máximo que alcanza; los demás planes, el promedio (147 y 129 en el mismo archivo).
                    bitrateKbps = listOfNotNull(QualityClassifier.estimateBitrateKbps(size, track.durationMs), peakKbps).minOrNull(),
                    sampleRateHz = format.audioSampleRate?.takeIf { it > 0 },
                    sizeBytes = size,
                    expiresAtMs = youtubeExpiryMs(absolute),
                )
            }
        if (audio.isEmpty()) throw IOException("Invidious no devolvió audio")
        return YouTubeCommon.sortBest(audio)
    }

    private fun YtDlpItem.toRemote() = RemoteTrack(
        source = TrackSource.YOUTUBE,
        sourceId = id,
        title = title,
        artist = YouTubeCommon.cleanArtist(artist.orEmpty()),
        album = album.orEmpty(),
        durationMs = (duration ?: 0.0).times(MS_PER_SECOND).toLong(),
        artworkUrl = thumbnail,
    )
}

@Serializable
internal data class YtDlpSearch(val items: List<YtDlpItem> = emptyList())

@Serializable
internal data class YtDlpItem(
    val id: String,
    val title: String = "",
    val artist: String? = null,
    val album: String? = null,
    val duration: Double? = null,
    val thumbnail: String? = null,
)

@Serializable
internal data class YtDlpResolve(val formats: List<YtDlpFormat> = emptyList())

@Serializable
internal data class YtDlpFormat(
    val url: String,
    val mime: String? = null,
    /** kbps promedio de audio. */
    val abr: Double? = null,
    /** Frecuencia de muestreo en Hz. */
    val asr: Int? = null,
    val filesize: Long? = null,
    /** Caducidad en epoch segundos. */
    val expires: Long? = null,
    @SerialName("http_headers") val headers: Map<String, String> = emptyMap(),
)

@Serializable
internal data class InvidiousVideo(
    val type: String = "",
    val videoId: String = "",
    val title: String = "",
    val author: String = "",
    val lengthSeconds: Long = 0,
)

@Serializable
internal data class InvidiousVideoDetails(val adaptiveFormats: List<InvidiousFormat> = emptyList())

@Serializable
internal data class InvidiousFormat(
    val url: String = "",
    /** "audio/webm; codecs=\"opus\"". */
    val type: String = "",
    /** bits por segundo, como texto. */
    val bitrate: String = "",
    /** Tamaño en bytes, como texto. */
    val clen: String = "",
    val audioSampleRate: Int? = null,
)

private const val BITS_PER_KBIT = 1000
