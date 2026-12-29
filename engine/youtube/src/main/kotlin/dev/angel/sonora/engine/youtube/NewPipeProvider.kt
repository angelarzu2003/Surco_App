package dev.angel.sonora.engine.youtube

import android.content.Context
import android.net.ConnectivityManager
import android.telephony.TelephonyManager
import com.grack.nanojson.JsonObject
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.chain.SongUnavailableException
import dev.angel.sonora.engine.streaming.net.youtubeExpiryMs
import dev.angel.sonora.engine.streaming.provider.YouTubeCommon
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.YoutubeStreamHelper
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Plan A: [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) dentro de la app. Es el más
 * rápido (sin servidor) y busca en YouTube Music; se rompe cuando YouTube cambia y hay que subir la versión.
 * [network]: la red de ahora, para que el descanso de [SearchRest] valga solo en la que rechazó las búsquedas.
 */
@Singleton
class NewPipeProvider(
    private val client: OkHttpClient,
    private val networkCountry: () -> String?,
    private val network: () -> Long? = { null },
) : SourceProvider {

    @Inject constructor(client: OkHttpClient, @ApplicationContext context: Context) :
        this(client, { networkCountryOf(context) }, { networkOf(context) })

    constructor(client: OkHttpClient) : this(client, { null })

    override val id = ProviderId.NEWPIPE

    @Volatile private var initialized = false

    private val pace = SearchPace()

    override fun isEnabled(settings: StreamingSettings) = settings.youtubeEnabled && settings.newPipeEnabled

    /**
     * Las canciones de YouTube Music y, si entre ellas no está lo buscado, también sus videos. La búsqueda de canciones
     * a veces no trae una que sí existe: "Blue Cheese Mulasaki Ima" en México no la daba (en EE. UU., primera) y
     * "mulasaki ima blue cheese" en ningún país; la de videos la daba primera siempre (medido 16/12).
     */
    override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
        val songs = blocking { find(query, YoutubeSearchQueryHandlerFactory.MUSIC_SONGS) { it.toRemote(artistIsKnown = true) } }
        if (!SearchRescue.needsVideos(query, songs)) return songs.take(limit)
        val videos = try {
            blocking { find(query, YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS) { it.toRemote() } }
        } catch (e: InterruptedIOException) {
            if (Thread.currentThread().isInterrupted) throw e
            emptyList()
        } catch (
            // Los videos son un extra: si fallan, quedan las canciones.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.SEARCH_SOURCE, e)
            emptyList()
        }
        return SearchRescue.withVideos(songs, videos, limit)
    }

    /** Para buscar muchas seguidas (importar una lista): [search], al paso que YouTube aguanta ([SearchPace]). */
    suspend fun searchInTurn(query: String, limit: Int): List<RemoteTrack> {
        pace.awaitTurn()
        return search(query, limit)
    }

    private fun find(query: String, filter: String, convert: (StreamInfoItem) -> RemoteTrack?): List<RemoteTrack> {
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf(filter), "")
        extractor.fetchPage()
        return extractor.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull(convert)
    }

    override suspend fun suggestions(query: String): List<String> = blocking {
        ServiceList.YouTube.suggestionExtractor.suggestionList(query).orEmpty()
    }

    /**
     * Primero el cliente visionOS: sin "poToken" (esta app no lo genera) es el que YouTube sigue sirviendo. Si no entrega
     * audio, se usa lo de siempre (StreamInfo).
     */
    override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> = blocking {
        val visionOs = try {
            visionOsCandidates(track.sourceId)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: InterruptedIOException) {
            // La cadena cortó el intento por tiempo: no se sigue con el otro camino. Un simple "tardó la red" sí.
            if (Thread.currentThread().isInterrupted) throw e
            emptyList()
        } catch (
            // Cualquier cambio de YouTube en este cliente solo hace que se use el camino de siempre.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.SOURCE_YOUTUBE, e)
            emptyList()
        }
        visionOs.ifEmpty { extractorCandidates(track) }
    }

    /**
     * Baja y analiza el reproductor JavaScript de YouTube (`base.js`) para que la primera canción de la sesión no lo
     * haga: es lo que la volvía lenta. [YoutubeJavaScriptPlayerManager.getSignatureTimestamp] es la llamada pública más
     * barata que lo consigue: con el id vacío (NewPipe lo admite) saca el reproductor del recurso `iframe_api` de YouTube,
     * sin pedir ninguna canción, y lo deja en la caché de NewPipe junto a la marca de firma. No prepara la función que
     * descifra el parámetro "n": hace falta una dirección real (con una de muestra NewPipe falla, y tarda más de lo que
     * ahorra). Medido con LiveWarmupTest en una PC: la primera canción baja de ~850 a ~400 ms; las siguientes, ~200 ms.
     */
    override suspend fun prepare() {
        blocking { YoutubeJavaScriptPlayerManager.getSignatureTimestamp("") }
    }

    /** Audio del cliente visionOS, ya listo para pedirse (URL descifrada y agente de visionOS). */
    private fun visionOsCandidates(videoId: String): List<StreamCandidate> {
        val headers = mapOf(USER_AGENT to YoutubeParsingHelper.getVisionOsUserAgent(null))
        val candidates = visionOsFormats(videoId)
            .filter { it.mimeType.startsWith("audio/") }
            .map { format ->
                StreamCandidate(
                    provider = id,
                    url = format.url,
                    mimeType = format.mimeType,
                    bitrateKbps = (format.bitrate / BITS_PER_KBIT).toInt().takeIf { it > 0 },
                    sampleRateHz = format.sampleRateHz,
                    sizeBytes = format.sizeBytes,
                    expiresAtMs = youtubeExpiryMs(format.url),
                    headers = headers,
                )
            }
        return YouTubeCommon.sortBest(candidates)
    }

    /**
     * Formatos (audio y video) que el reproductor de YouTube entrega al cliente visionOS, con el mismo código que usa
     * NewPipe. Lo usan la música y los videos ([NewPipeVideoSource]). Vacío si el video no se puede ver así.
     * Debe llamarse dentro de [blocking].
     */
    internal fun visionOsFormats(videoId: String): List<VisionOsFormat> {
        val cpn = YoutubeParsingHelper.generateContentPlaybackNonce()
        val response = YoutubeStreamHelper.getVisionOsPlayerResponse(
            NewPipe.getPreferredContentCountry(),
            NewPipe.getPreferredLocalization(),
            videoId,
            cpn,
        )
        val status = response.getObject("playabilityStatus").getString("status", "")
        if (status != PLAYABLE) return emptyList()
        val streaming = response.getObject("streamingData")
        return (streaming.getArray("adaptiveFormats") + streaming.getArray("formats"))
            .filterIsInstance<JsonObject>()
            .filter { !it.getString("url", "").isNullOrBlank() }
            .mapNotNull { format ->
                // El parámetro "n" se descifra con el reproductor de YouTube (sin eso responde 403); "cpn" como NewPipe.
                val deobfuscated = try {
                    YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(videoId, format.getString("url"))
                } catch (e: ParsingException) {
                    Faults.note(ErrorCode.SOURCE_YOUTUBE, e)
                    return@mapNotNull null
                }
                VisionOsFormat(
                    itag = format.getInt("itag", 0),
                    url = "$deobfuscated&cpn=$cpn",
                    mimeType = format.getString("mimeType", ""),
                    bitrate = format.getLong("averageBitrate", format.getLong("bitrate", 0L)),
                    sampleRateHz = format.getString("audioSampleRate", "")?.toIntOrNull(),
                    sizeBytes = format.getString("contentLength", "")?.toLongOrNull(),
                    // Videos con doblajes: varias pistas con el mismo itag; "id" distingue cada idioma.
                    audioTrackId = format.getObject("audioTrack").getString("id", null),
                )
            }
    }

    internal data class VisionOsFormat(
        val itag: Int,
        val url: String,
        val mimeType: String,
        val bitrate: Long,
        val sampleRateHz: Int?,
        val sizeBytes: Long?,
        val audioTrackId: String? = null,
    )

    private fun extractorCandidates(track: RemoteTrack): List<StreamCandidate> {
        val info = try {
            StreamInfo.getInfo(ServiceList.YouTube, "$WATCH_URL${track.sourceId}")
        } catch (e: ContentNotAvailableException) {
            // Borrada, bloqueada en el país, solo para mayores o de pago: es de la canción, no de NewPipe.
            throw SongUnavailableException("La canción no está disponible en YouTube", e)
        }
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
                    headers = streamHeaders(audio.content),
                )
            }
        if (candidates.isEmpty()) throw IOException("NewPipe no encontró audio directo")
        return YouTubeCommon.sortBest(candidates)
    }

    /** Ver [youTubeStreamHeaders]. */
    internal fun streamHeaders(url: String): Map<String, String> = youTubeStreamHeaders(url)

    /** NewPipe es bloqueante: corre en IO y se interrumpe si la cadena corta el intento por tiempo. */
    internal suspend fun <T> blocking(block: () -> T): T = runInterruptible(Dispatchers.IO) {
        ensureInitialized()
        block()
    }

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                // Resultados y tendencias en el idioma del teléfono y del país donde está: el de la red celular (un
                // teléfono en "English (United States)" en México buscaba como en EE. UU. y le salían otras canciones
                // que a quien lo tiene en español de México). Sin red celular, el país del idioma.
                val locale = Locale.getDefault()
                val country = networkCountry() ?: locale.country.ifBlank { DEFAULT_COUNTRY }
                val downloader = OkHttpNewPipeDownloader(client, SearchRest(network), pace)
                NewPipe.init(downloader, Localization(locale.language, country), ContentCountry(country))
                initialized = true
            }
        }
    }

    /** [artistIsKnown]: viene de la búsqueda de canciones, donde el nombre es el artista y no el canal que la subió. */
    internal fun StreamInfoItem.toRemote(artistIsKnown: Boolean = false): RemoteTrack? {
        val videoId = YouTubeCommon.videoIdFromUrl(url) ?: return null
        val artist = YouTubeCommon.creditedArtist(uploaderName.orEmpty(), name.orEmpty(), channelIsArtist = artistIsKnown)
        return RemoteTrack(
            source = TrackSource.YOUTUBE,
            sourceId = videoId,
            title = YouTubeCommon.songTitle(YouTubeCommon.cleanTitle(name), artist),
            artist = artist,
            durationMs = duration.coerceAtLeast(0) * MS_PER_SECOND,
            artworkUrl = YouTubeCommon.largerThumbnail(thumbnails.maxByOrNull { it.height }?.url),
            // La búsqueda de "canciones" de YouTube Music no las dice (-1); la de videos y los relacionados, sí.
            views = viewCount.takeIf { it >= 0 },
        )
    }

    private companion object {
        const val WATCH_URL = "https://www.youtube.com/watch?v="
        const val MS_PER_SECOND = 1000L
        const val DEFAULT_COUNTRY = "US"
        const val USER_AGENT = "User-Agent"
        const val PLAYABLE = "OK"
        const val BITS_PER_KBIT = 1000L
    }
}

/** País de la red celular (o de la SIM) en mayúsculas, "MX"; null en un teléfono sin línea (solo Wi-Fi). */
private fun networkCountryOf(context: Context): String? {
    val telephony = context.getSystemService(TelephonyManager::class.java) ?: return null
    val iso = telephony.networkCountryIso?.takeIf { it.length == 2 } ?: telephony.simCountryIso?.takeIf { it.length == 2 }
    return iso?.uppercase(Locale.ROOT)
}

/** La red por la que sale todo ahora mismo (cambia al pasar de Wi-Fi a datos); null sin red. */
private fun networkOf(context: Context): Long? = context.getSystemService(ConnectivityManager::class.java)?.activeNetwork?.networkHandle
