package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.chain.SongUnavailableException
import dev.angel.sonora.engine.streaming.net.ApiJson
import dev.angel.sonora.engine.streaming.net.limitedText
import dev.angel.sonora.engine.streaming.net.read
import dev.angel.sonora.engine.streaming.net.youtubeExpiryMs
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * "YouTube directo", el primero que se pide. Usa la API interna de YouTube (InnerTube, `/youtubei/v1/player`) como la app
 * de YouTube para creadores (IOS_PRODUCER): recibe direcciones de audio directas (AAC), sin firma que descifrar y sin el
 * "poToken" que YouTube ya exige a los clientes de iPhone, Android y, por ratos, visionOS (el de NewPipe): sin él corta
 * la canción con un 403 a los segundos. Medido el 22/12/2026 con 24 canciones: 23 enteras, sin un solo rechazo, en
 * ~0,3 s (la otra ya no existe); el cliente de iPhone de antes, ninguna.
 * Es independiente del código de NewPipe y no depende de servidores de terceros. Solo reproduce (no busca).
 * Si YouTube deja de aceptar esta versión del cliente, se actualiza en [StreamingConfig].
 */
@Singleton
class InnerTubeProvider @Inject constructor(private val client: OkHttpClient, private val config: StreamingConfig) : SourceProvider {

    override val id = ProviderId.INNERTUBE

    override val canSearch = false

    override fun isEnabled(settings: StreamingSettings) = settings.youtubeEnabled && settings.innerTubeEnabled

    override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "IOS_PRODUCER")
                    put("clientVersion", config.innerTubeIosVersion)
                    put("deviceMake", "Apple")
                    put("deviceModel", config.innerTubeIosDevice)
                    put("osName", "iPhone")
                    put("osVersion", config.innerTubeIosOs)
                    put("hl", "es")
                }
            }
            put("videoId", track.sourceId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val request = Request.Builder()
            .url(config.innerTubePlayerUrl)
            .header("User-Agent", userAgent())
            .header("X-YouTube-Client-Name", IOS_CLIENT_ID)
            .header("X-YouTube-Client-Version", config.innerTubeIosVersion)
            .post(body.toString().toRequestBody(JSON))
            .build()
        val player = client.newCall(request).read { response ->
            response.takeIf { it.isSuccessful }?.let { ApiJson.decodeFromString(InnerTubePlayer.serializer(), it.limitedText()) }
        }
        val status = player?.playabilityStatus
        if (player == null || status?.status != PLAYABLE) throw notPlayable(status)
        val audio = player.streamingData.adaptiveFormats
            .filter { it.mimeType.startsWith("audio/") && !it.url.isNullOrBlank() }
            .map { format ->
                val url = format.url.orEmpty()
                StreamCandidate(
                    provider = id,
                    url = url,
                    mimeType = format.mimeType,
                    bitrateKbps = ((format.averageBitrate ?: format.bitrate) / BITS_PER_KBIT).toInt().takeIf { it > 0 },
                    sampleRateHz = format.audioSampleRate?.toIntOrNull(),
                    sizeBytes = format.contentLength?.toLongOrNull(),
                    expiresAtMs = youtubeExpiryMs(url),
                    // Las direcciones se descargan con el mismo agente que las pidió.
                    headers = mapOf("User-Agent" to userAgent()),
                )
            }
        return YouTubeCommon.sortBest(audio).ifEmpty { throw IOException("YouTube no devolvió audio directo") }
    }

    /**
     * "ERROR" (borrada) o "UNPLAYABLE" (país, edad) son de la canción. "LOGIN_REQUIRED" (comprobar que no es un bot) o sin
     * respuesta sí son del plan y siguen contando como su fallo.
     */
    private fun notPlayable(status: InnerTubeStatus?): IOException = if (status?.status in SONG_PROBLEMS) {
        SongUnavailableException("YouTube no tiene la canción: ${status?.reason.orEmpty()}".trim())
    } else {
        IOException("YouTube no entregó el audio: ${status?.status.orEmpty()} ${status?.reason.orEmpty()}".trim())
    }

    private fun userAgent(): String =
        "$APP/${config.innerTubeIosVersion} (${config.innerTubeIosDevice}; U; CPU iOS ${config.innerTubeIosAgentOs} like Mac OS X;)"

    private companion object {
        const val APP = "com.google.ios.youtubeproducer"
        const val IOS_CLIENT_ID = "92"
        const val PLAYABLE = "OK"
        val SONG_PROBLEMS = setOf("ERROR", "UNPLAYABLE")
        const val BITS_PER_KBIT = 1000L
        val JSON = "application/json".toMediaType()
    }
}

@Serializable
internal data class InnerTubePlayer(
    val playabilityStatus: InnerTubeStatus = InnerTubeStatus(),
    val streamingData: InnerTubeStreaming = InnerTubeStreaming(),
)

@Serializable
internal data class InnerTubeStatus(val status: String = "", val reason: String? = null)

@Serializable
internal data class InnerTubeStreaming(val adaptiveFormats: List<InnerTubeFormat> = emptyList())

@Serializable
internal data class InnerTubeFormat(
    val url: String? = null,
    /** "audio/mp4; codecs=\"mp4a.40.2\"". */
    val mimeType: String = "",
    val bitrate: Long = 0,
    val averageBitrate: Long? = null,
    /** Texto: "44100". */
    val audioSampleRate: String? = null,
    /** Texto: tamaño en bytes. */
    val contentLength: String? = null,
)
