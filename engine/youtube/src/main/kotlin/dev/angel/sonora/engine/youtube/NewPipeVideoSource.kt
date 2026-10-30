package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.model.VideoAudio
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoLinks
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoStream
import dev.angel.sonora.core.domain.repository.VideoSource
import dev.angel.sonora.engine.streaming.provider.YouTubeCommon
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import dev.angel.sonora.core.domain.model.AudioKind
import org.schabi.newpipe.extractor.stream.AudioStream

/**
 * Videos de YouTube con NewPipe (el mismo motor del Plan A). YouTube entrega la imagen y el sonido por separado en
 * todas las calidades (144p a 4K); el reproductor los une. Solo 360p viene con sonido incluido.
 */
@Singleton
class NewPipeVideoSource @Inject constructor(private val newPipe: NewPipeProvider) : VideoSource {

    override suspend fun search(query: String): List<VideoResult> = newPipe.blocking {
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        extractor.fetchPage()
        extractor.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toResult() }
    }

    override suspend fun details(id: String): VideoDetails = newPipe.blocking {
        val info = StreamInfo.getInfo(ServiceList.YouTube, "$WATCH_URL$id")
        val streams = info.videoOnlyStreams
            .filter { it.isDirect() && it.height > 0 }
            // El promedio (lo que de verdad se descarga); el "bitrate" de YouTube es el pico.
            .map { VideoStream(it.height, it.fps, it.codec.orEmpty(), it.content, it.format?.mimeType, it.averageBitrate()) }
            .sortedWith(compareByDescending<VideoStream> { it.height }.thenByDescending { it.fps })
        val audioTracks = audioTracks(info.audioStreams.filter { it.isDirect() })
        val audio = audioTracks.firstOrNull()
        val muxed = info.videoStreams
            .filter { it.isDirect() }
            .maxByOrNull { it.height }
            ?.let { VideoStream(it.height, it.fps, it.codec.orEmpty(), it.content, it.format?.mimeType) }
        val hls = info.hlsUrl.takeIf { it.isNotBlank() }
        val separate = streams.isNotEmpty() && audio != null
        if (!separate && muxed == null && hls == null) throw IOException("El video no tiene calidades")
        VideoDetails(
            id = id,
            title = info.name,
            channel = info.uploaderName.orEmpty(),
            durationMs = info.duration.coerceAtLeast(0) * MS_PER_SECOND,
            description = info.description?.let { if (it.type == Description.HTML) plainText(it.content) else it.content }.orEmpty(),
            thumbnailUrl = info.thumbnails.maxByOrNull { it.height }?.url,
            views = info.viewCount.takeIf { it >= 0 },
            streams = streams,
            audio = audio,
            muxed = muxed,
            hlsUrl = hls,
            related = info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { it.toResult() },
            audioTracks = audioTracks,
        )
    }

    /**
     * La de mejor calidad de cada pista. Primero la original: así un video en español suena en español aunque
     * YouTube le haya puesto un doblaje automático al inglés (que suele tener más calidad y ganaba antes).
     */
    private fun audioTracks(streams: List<AudioStream>): List<VideoAudio> {
        // Después de la original, el doblaje al idioma del teléfono; luego el resto por nombre.
        val phone = Locale.getDefault()
        return streams
            .groupBy { it.audioTrackId }
            .values
            .map { same -> same.maxBy { it.averageBitrate } }
            .map { stream ->
                val audio = VideoAudio(
                    url = stream.content,
                    mimeType = stream.format?.mimeType,
                    bitrateKbps = stream.averageBitrate.takeIf { it > 0 },
                    trackId = stream.audioTrackId,
                    // "Árabe", "Español (Latinoamérica)": en el idioma del teléfono.
                    language = stream.audioLocale?.getDisplayName(phone)?.replaceFirstChar(Char::uppercaseChar)
                        ?: stream.audioTrackName,
                    kind = when (stream.audioTrackType?.name) {
                        null, "ORIGINAL" -> AudioKind.ORIGINAL
                        "DUBBED" -> AudioKind.DUBBED
                        "DESCRIPTIVE" -> AudioKind.DESCRIPTIVE
                        else -> AudioKind.OTHER
                    },
                )
                audio to (stream.audioLocale?.language == phone.language)
            }
            .sortedWith(
                compareBy<Pair<VideoAudio, Boolean>> { it.first.kind.ordinal }
                    .thenBy { !it.second }
                    .thenBy { it.first.language.orEmpty() },
            )
            .map { it.first }
    }

    private fun Stream.isDirect() = isUrl && deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && !content.isNullOrBlank()

    private fun org.schabi.newpipe.extractor.stream.VideoStream.averageBitrate(): Int? =
        (itagItem?.averageBitrate?.takeIf { it > 0 } ?: bitrate.takeIf { it > 0 })?.let { it / BITS_PER_KBIT }

    private fun StreamInfoItem.toResult(): VideoResult? {
        val videoId = VideoLinks.videoId(url) ?: YouTubeCommon.videoIdFromUrl(url) ?: return null
        val live = streamType == StreamType.LIVE_STREAM
        return VideoResult(
            id = videoId,
            title = name,
            channel = uploaderName.orEmpty(),
            durationMs = if (live) 0 else duration.coerceAtLeast(0) * MS_PER_SECOND,
            thumbnailUrl = thumbnails.maxByOrNull { it.height }?.url,
            views = viewCount.takeIf { it >= 0 },
            uploaded = textualUploadDate,
            isLive = live,
        )
    }

    internal companion object {
        /** La descripción llega en HTML ("<br>", "<a href=…>", "&amp;"): se deja solo el texto. */
        fun plainText(html: String): String = html
            .replace(BREAK, "\n")
            .replace(TAG, "")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .trim()

        private val BREAK = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
        private val TAG = Regex("<[^>]+>")
        private const val WATCH_URL = "https://www.youtube.com/watch?v="
        private const val MS_PER_SECOND = 1000L
        private const val BITS_PER_KBIT = 1000
    }
}
