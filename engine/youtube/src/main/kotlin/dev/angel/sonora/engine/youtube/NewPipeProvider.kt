package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.net.youtubeExpiryMs
import dev.angel.sonora.engine.streaming.provider.YouTubeCommon
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Plan A: [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) dentro de la app. Es el más
 * rápido (sin servidor) y busca en YouTube Music; se rompe cuando YouTube cambia y hay que subir la versión.
 */
@Singleton
class NewPipeProvider @Inject constructor(private val client: OkHttpClient) : SourceProvider {

    override val id = ProviderId.NEWPIPE

    @Volatile private var initialized = false

    override fun isEnabled(settings: StreamingSettings) = settings.youtubeEnabled && settings.newPipeEnabled

    override suspend fun search(query: String, limit: Int): List<RemoteTrack> = blocking {
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), "")
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { it.toRemote() }
            .take(limit)
    }

    override suspend fun suggestions(query: String): List<String> = blocking {
        ServiceList.YouTube.suggestionExtractor.suggestionList(query).orEmpty()
    }

    override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> = blocking {
        val info = StreamInfo.getInfo(ServiceList.YouTube, "$WATCH_URL${track.sourceId}")
        val candidates = info.audioStreams
            // Solo audio directo por HTTP; DASH/HLS necesitarían otro tipo de fuente en el reproductor.
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && !it.content.isNullOrBlank() }
            .map { audio ->
                StreamCandidate(
                    provider = id,
                    url = audio.content,
                    // "audio/webm; codecs=\"opus\"": el códec va en el tipo para el indicador de calidad.
                    mimeType = audio.format?.mimeType?.let { mime -> audio.codec?.let { "$mime; codecs=\"$it\"" } ?: mime },
                    bitrateKbps = audio.averageBitrate.takeIf { it > 0 },
                    sampleRateHz = audio.itagItem?.sampleRate?.takeIf { it > 0 },
                    sizeBytes = audio.itagItem?.contentLength?.takeIf { it > 0 },
                    expiresAtMs = youtubeExpiryMs(audio.content),
                )
            }
        if (candidates.isEmpty()) throw IOException("NewPipe no encontró audio directo")
        YouTubeCommon.sortBest(candidates)
    }

    /** NewPipe es bloqueante: corre en IO y se interrumpe si la cadena corta el intento por tiempo. */
    internal suspend fun <T> blocking(block: () -> T): T = runInterruptible(Dispatchers.IO) {
        ensureInitialized()
        block()
    }

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                // Resultados y tendencias en el idioma y país del teléfono.
                val locale = Locale.getDefault()
                val country = locale.country.ifBlank { DEFAULT_COUNTRY }
                NewPipe.init(OkHttpNewPipeDownloader(client), Localization(locale.language, country), ContentCountry(country))
                initialized = true
            }
        }
    }

    internal fun StreamInfoItem.toRemote(): RemoteTrack? {
        val videoId = YouTubeCommon.videoIdFromUrl(url) ?: return null
        return RemoteTrack(
            source = TrackSource.YOUTUBE,
            sourceId = videoId,
            title = YouTubeCommon.cleanTitle(name),
            artist = YouTubeCommon.cleanArtist(uploaderName.orEmpty()),
            durationMs = duration.coerceAtLeast(0) * MS_PER_SECOND,
            artworkUrl = YouTubeCommon.largerThumbnail(thumbnails.maxByOrNull { it.height }?.url),
        )
    }

    private companion object {
        const val WATCH_URL = "https://www.youtube.com/watch?v="
        const val MS_PER_SECOND = 1000L
        const val DEFAULT_COUNTRY = "US"
    }
}
