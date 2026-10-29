package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.net.MS_PER_SECOND
import dev.angel.sonora.engine.streaming.net.getJson
import dev.angel.sonora.engine.streaming.net.youtubeExpiryMs
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Plan C: una instancia de [Piped](https://github.com/TeamPiped/Piped). Entrega el audio a través de su
 * proxy, así que funciona aunque YouTube bloquee al teléfono. Sin una configurada se eligen solas entre las públicas
 * ([PublicInstances]), que se caen seguido.
 */
@Singleton
class PipedProvider @Inject constructor(
    private val client: OkHttpClient,
    private val settings: CurrentSettings,
    private val publicInstances: PublicInstances,
) : SourceProvider {

    override val id = ProviderId.PIPED

    override fun isEnabled(settings: StreamingSettings) = settings.youtubeEnabled

    override suspend fun search(query: String, limit: Int): List<RemoteTrack> = withBase { base -> search(base, query, limit) }

    override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> = withBase { base -> resolve(base, track) }

    /** La instancia configurada o, sin ella, una pública que responda. */
    private suspend fun <T> withBase(block: suspend (String) -> T): T {
        val configured = settings.get().pipedUrl
        return if (configured.isNotBlank()) block(configured) else publicInstances.use(PublicService.PIPED, block)
    }

    private suspend fun search(base: String, query: String, limit: Int): List<RemoteTrack> {
        val url = "$base/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("filter", "music_songs")
            .build()
        return client.getJson(url, PipedSearch.serializer()).items
            .filter { it.type == "stream" && it.duration > 0 }
            .mapNotNull { it.toRemote() }
            .take(limit)
    }

    private suspend fun resolve(base: String, track: RemoteTrack): List<StreamCandidate> {
        val streams = client.getJson("$base/streams/${track.sourceId}".toHttpUrl(), PipedStreams.serializer())
        val candidates = streams.audioStreams.filter { it.url.isNotBlank() && !it.videoOnly }.map { audio ->
            StreamCandidate(
                provider = id,
                url = audio.url,
                mimeType = audio.mimeType,
                bitrateKbps = audio.bitrate.takeIf { it > 0 }?.div(BITS_PER_KBIT),
                sizeBytes = audio.contentLength.takeIf { it > 0 },
                expiresAtMs = youtubeExpiryMs(audio.url),
            )
        }
        if (candidates.isEmpty()) throw IOException("Piped no devolvió audio")
        return YouTubeCommon.sortBest(candidates)
    }

    private fun PipedItem.toRemote(): RemoteTrack? {
        val videoId = YouTubeCommon.videoIdFromUrl(url) ?: return null
        return RemoteTrack(
            source = TrackSource.YOUTUBE,
            sourceId = videoId,
            title = YouTubeCommon.cleanTitle(title),
            artist = YouTubeCommon.cleanArtist(uploaderName.orEmpty()),
            durationMs = duration * MS_PER_SECOND,
            artworkUrl = YouTubeCommon.largerThumbnail(thumbnail),
        )
    }

    private companion object {
        const val BITS_PER_KBIT = 1000
    }
}

@Serializable
internal data class PipedSearch(val items: List<PipedItem> = emptyList())

@Serializable
internal data class PipedItem(
    val url: String,
    val type: String = "",
    val title: String = "",
    val thumbnail: String? = null,
    val uploaderName: String? = null,
    val duration: Long = 0,
)

@Serializable
internal data class PipedStreams(val audioStreams: List<PipedAudio> = emptyList())

@Serializable
internal data class PipedAudio(
    val url: String = "",
    val mimeType: String? = null,
    val codec: String? = null,
    val bitrate: Int = 0,
    val contentLength: Long = 0,
    val videoOnly: Boolean = false,
)
