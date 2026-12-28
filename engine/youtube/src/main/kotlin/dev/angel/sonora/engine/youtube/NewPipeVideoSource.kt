package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.AudioKind
import dev.angel.sonora.core.domain.model.VideoAudio
import dev.angel.sonora.core.domain.model.VideoChapter
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoLinks
import dev.angel.sonora.core.domain.model.VideoPage
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoStream
import dev.angel.sonora.core.domain.model.VideoSubtitle
import dev.angel.sonora.core.domain.model.VideoText
import dev.angel.sonora.core.domain.repository.VideoSource
import dev.angel.sonora.core.domain.repository.VideosPausedException
import dev.angel.sonora.engine.streaming.provider.YouTubeCommon
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.SubtitlesStream

/**
 * Videos de YouTube con NewPipe (el mismo motor del Plan A). YouTube entrega la imagen y el sonido por separado en
 * todas las calidades (144p a 4K); el reproductor los une. Solo 360p viene con sonido incluido.
 */
@Singleton
class NewPipeVideoSource @Inject constructor(private val newPipe: NewPipeProvider) : VideoSource {

    override suspend fun search(query: String): VideoPage = newPipe.blocking {
        val extractor = searchExtractor(query)
        extractor.fetchPage()
        // YouTube corrige lo mal escrito y busca lo corregido: se guarda y se muestra así.
        val corrected = extractor.searchSuggestion.takeIf { extractor.isCorrectedSearch && it.isNotBlank() }
        page(query, extractor.initialPage).copy(corrected = corrected)
    }

    /** Lo siguiente de la misma búsqueda: YouTube da ~20 por página y una continuación para pedir más. */
    override suspend fun more(page: VideoPage): VideoPage {
        val next = page.next as? SearchContinuation ?: return VideoPage(emptyList(), null)
        return newPipe.blocking { page(next.query, searchExtractor(next.query).getPage(next.page)) }
    }

    private fun searchExtractor(query: String) =
        ServiceList.YouTube.getSearchExtractor(query, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")

    private fun page(query: String, items: ListExtractor.InfoItemsPage<InfoItem>) = VideoPage(
        items = items.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toResult() }.distinctBy { it.id },
        next = items.nextPage?.takeIf { Page.isValid(it) }?.let { SearchContinuation(query, it) },
    )

    /** Por dónde seguir una búsqueda (lo guarda [VideoPage.next]; para el resto de la app es opaco). */
    private data class SearchContinuation(val query: String, val page: Page)

    override suspend fun details(id: String): VideoDetails = newPipe.blocking {
        val info = try {
            StreamInfo.getInfo(ServiceList.YouTube, "$WATCH_URL$id")
        } catch (e: SignInConfirmNotBotException) {
            throw VideosPausedException(e)
        }
        val urls = PreferredUrls(visionOs(id))
        val streams = info.videoOnlyStreams
            .filter { it.isDirect() && it.height > 0 }
            // El promedio si lo hay (YouTube casi nunca lo da: queda el pico) y el tamaño exacto, que sí da (medido el 10/12).
            .map {
                VideoStream(it.height, it.fps, it.codec.orEmpty(), urls.of(it), it.format?.mimeType, it.averageBitrate(), it.exactSize())
            }
            .sortedWith(compareByDescending<VideoStream> { it.height }.thenByDescending { it.fps })
        val directAudio = info.audioStreams.filter { it.isDirect() }
        val audioTracks = audioTracks(directAudio, urls)
        val audio = audioTracks.firstOrNull()
        val muxed = info.videoStreams
            .filter { it.isDirect() }
            .maxByOrNull { it.height }
            ?.let { VideoStream(it.height, it.fps, it.codec.orEmpty(), urls.of(it), it.format?.mimeType) }
        val hls = info.hlsUrl.takeIf { it.isNotBlank() }
        val separate = streams.isNotEmpty() && audio != null
        if (!separate && muxed == null && hls == null) throw IOException("El video no tiene calidades")
        VideoDetails(
            id = id,
            title = info.name,
            channel = info.uploaderName.orEmpty(),
            durationMs = info.duration.coerceAtLeast(0) * MS_PER_SECOND,
            description = info.description?.let { if (it.type == Description.Type.HTML) plainText(it.content) else it.content }.orEmpty(),
            thumbnailUrl = info.thumbnails.maxByOrNull { it.height }?.url,
            views = info.viewCount.takeIf { it >= 0 },
            streams = streams,
            audio = audio,
            muxed = muxed,
            hlsUrl = hls,
            // Sin repetidos: las listas usan el id (y el inicio del capítulo) de clave, y una clave repetida cierra la app.
            related = info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { it.toResult() }.distinctBy { it.id },
            audioTracks = audioTracks,
            subtitles = subtitles(info.subtitles),
            chapters = info.streamSegments.map { VideoChapter(it.title, it.startTimeSeconds * MS_PER_SECOND) }
                .distinctBy { it.startMs },
            allAudio = allAudio(directAudio, urls),
        )
    }

    /** Se pide de nuevo la página del video, pero en su idioma: así llegan el título y la descripción sin traducir. */
    override suspend fun text(id: String, languageCode: String): VideoText? = runCatching {
        newPipe.blocking {
            val locale = Locale.forLanguageTag(languageCode)
            val extractor = ServiceList.YouTube.getStreamExtractor("$WATCH_URL$id")
            extractor.forceLocalization(Localization(locale.language, locale.country.ifBlank { null }))
            extractor.fetchPage()
            val description = extractor.description
            VideoText(
                title = extractor.name,
                description = if (description.type == Description.Type.HTML) plainText(description.content) else description.content,
            )
        }
    }.onFailure {
        if (it is CancellationException) throw it
        Faults.note(ErrorCode.VIDEO_LOAD, it, "título original")
    }.getOrNull()

    /**
     * Un subtítulo por idioma en WebVTT (el que entiende el reproductor): primero los del canal, luego los automáticos;
     * dentro de cada grupo, el idioma del teléfono primero. NewPipe suele listarlos en TTML; YouTube entrega el mismo
     * subtítulo en WebVTT cambiando `fmt` en la dirección.
     */
    private fun subtitles(streams: List<SubtitlesStream>): List<VideoSubtitle> {
        val phone = Locale.getDefault()
        return streams
            .filter { it.isUrl && (it.format == MediaFormat.VTT || it.format == MediaFormat.TTML) && !it.content.isNullOrBlank() }
            .distinctBy { it.languageTag to it.isAutoGenerated }
            .sortedWith(
                compareBy<SubtitlesStream> { it.isAutoGenerated }
                    .thenBy { it.locale?.language != phone.language }
                    .thenBy { it.languageTag },
            )
            .map { stream ->
                VideoSubtitle(
                    url = if (stream.format == MediaFormat.VTT) stream.content else asWebVtt(stream.content),
                    languageCode = stream.languageTag,
                    label = stream.locale?.getDisplayName(phone)?.replaceFirstChar(Char::uppercaseChar) ?: stream.languageTag,
                    autoGenerated = stream.isAutoGenerated,
                )
            }
    }

    /**
     * La de mejor calidad de cada pista. Primero la original: así un video en español suena en español aunque
     * YouTube le haya puesto un doblaje automático al inglés (que suele tener más calidad y ganaba antes).
     */
    private fun audioTracks(streams: List<AudioStream>, urls: PreferredUrls): List<VideoAudio> {
        // Después de la original, el doblaje al idioma del teléfono; luego el resto por nombre.
        val phone = Locale.getDefault()
        return streams
            .groupBy { it.audioTrackId }
            .values
            .map { same -> same.maxBy { it.averageBitrate } }
            .sortedWith(
                compareBy<AudioStream> { kindOf(it).ordinal }
                    .thenBy { it.audioLocale?.language != phone.language }
                    .thenBy { languageOf(it, phone).orEmpty() },
            )
            .map { it.toVideoAudio(phone, urls) }
    }

    /** Para descargar: la mejor de cada pista en cada formato (MP4 necesita AAC; WebM, Opus). */
    private fun allAudio(streams: List<AudioStream>, urls: PreferredUrls): List<VideoAudio> {
        val phone = Locale.getDefault()
        return streams
            .groupBy { it.audioTrackId to it.format?.mimeType }
            .values
            .map { same -> same.maxBy { it.averageBitrate }.toVideoAudio(phone, urls) }
    }

    private fun AudioStream.toVideoAudio(phone: Locale, urls: PreferredUrls) = VideoAudio(
        url = urls.of(this),
        mimeType = format?.mimeType,
        bitrateKbps = averageBitrate.takeIf { it > 0 },
        trackId = audioTrackId,
        language = languageOf(this, phone),
        kind = kindOf(this),
        languageCode = audioLocale?.toLanguageTag(),
        sizeBytes = exactSize(),
    )

    /** "Árabe", "Español (Latinoamérica)": en el idioma del teléfono. */
    private fun languageOf(stream: AudioStream, phone: Locale): String? =
        stream.audioLocale?.getDisplayName(phone)?.replaceFirstChar(Char::uppercaseChar) ?: stream.audioTrackName

    private fun kindOf(stream: AudioStream): AudioKind = when (stream.audioTrackType?.name) {
        null, "ORIGINAL" -> AudioKind.ORIGINAL
        "DUBBED" -> AudioKind.DUBBED
        "DESCRIPTIVE" -> AudioKind.DESCRIPTIVE
        else -> AudioKind.OTHER
    }

    /**
     * Las URLs del cliente visionOS, si YouTube las da: NewPipe Extractor prefiere las del cliente Android, que sin
     * "poToken" (esta app no lo genera) suelen responder 403 y el video no arranca. Si falla, se usan las de siempre.
     */
    private fun visionOs(id: String): List<NewPipeProvider.VisionOsFormat> = try {
        newPipe.visionOsFormats(id)
    } catch (e: InterruptedException) {
        throw e
    } catch (
        // Cualquier cambio de YouTube en ese cliente solo deja las URLs de siempre.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.VIDEO_LOAD, e)
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        emptyList()
    }

    /** Cambia la URL de cada formato por la de visionOS del mismo itag (mismo archivo y calidad) y pista de audio. */
    private class PreferredUrls(private val visionOs: List<NewPipeProvider.VisionOsFormat>) {
        fun of(stream: Stream): String {
            val itag = stream.itagItem?.id ?: return stream.content
            val track = (stream as? AudioStream)?.audioTrackId
            return visionOs.firstOrNull { it.itag == itag && (track == null || it.audioTrackId == null || it.audioTrackId == track) }
                ?.url ?: stream.content
        }
    }

    private fun Stream.isDirect() = isUrl && deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && !content.isNullOrBlank()

    /** El tamaño exacto del archivo (contentLength de YouTube); null si no viene. */
    private fun Stream.exactSize(): Long? = itagItem?.contentLength?.takeIf { it > 0 }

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
            uploaded = UploadDates.localize(textualUploadDate),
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
            .replace("&apos;", "'")
            .replace(DECIMAL_ENTITY) { it.groupValues[1].toIntOrNull()?.let(::codePoint) ?: it.value }
            .replace(HEX_ENTITY) { it.groupValues[1].toIntOrNull(HEX)?.let(::codePoint) ?: it.value }
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .trim()

        private val BREAK = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
        private val TAG = Regex("<[^>]+>")
        private val DECIMAL_ENTITY = Regex("""&#(\d+);""")
        private val HEX_ENTITY = Regex("&#[xX]([0-9a-fA-F]+);")
        private const val HEX = 16

        /** Un número que no es ninguna letra (`&#9999999;`, cualquiera lo puede escribir en su descripción) impedía abrir el video. */
        private fun codePoint(code: Int): String = if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else ""

        /** La misma dirección de subtítulos de YouTube pero pidiendo WebVTT (`fmt=vtt`). */
        fun asWebVtt(url: String): String =
            if (FORMAT_PARAM.containsMatchIn(url)) url.replace(FORMAT_PARAM, "$1fmt=vtt") else "$url&fmt=vtt"

        private val FORMAT_PARAM = Regex("""([?&])fmt=[^&]*""")
        private const val WATCH_URL = "https://www.youtube.com/watch?v="
        private const val MS_PER_SECOND = 1000L
        private const val BITS_PER_KBIT = 1000
    }
}
