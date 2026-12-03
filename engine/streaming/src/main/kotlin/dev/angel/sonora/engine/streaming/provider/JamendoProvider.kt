package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.net.MS_PER_SECOND
import dev.angel.sonora.engine.streaming.net.getJson
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * [Jamendo](https://developer.jamendo.com/v3.0): música Creative Commons. Usa el `client_id` de la app o el que
 * se escriba en Ajustes ([CurrentSettings]). Su catálogo se escucha en FLAC, con el MP3 para datos o ahorro.
 */
@Singleton
class JamendoProvider @Inject constructor(
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val settings: CurrentSettings,
) : SourceProvider {

    override val id = ProviderId.JAMENDO

    override fun isEnabled(settings: StreamingSettings) = settings.jamendoReady

    override suspend fun search(query: String, limit: Int): List<RemoteTrack> = tracks(limit) {
        addQueryParameter("search", query)
    }

    override suspend fun trending(genre: ExploreGenre?, limit: Int): List<RemoteTrack> = tracks(limit) {
        addQueryParameter("order", "popularity_week")
        genre?.let { addQueryParameter("tags", it.jamendoTag) }
    }

    override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> {
        val result = request(1) { addQueryParameter("id", track.sourceId) }.firstOrNull()
            ?: throw IOException("Jamendo ya no tiene la pista ${track.sourceId}")
        return buildList {
            val audio = result.audio.orEmpty()
            // La misma dirección sirve para los dos formatos: solo cambia "format".
            if (audio.contains(FLAC_PARAM)) {
                add(StreamCandidate(id, audio, MIME_FLAC, bitDepth = CD_BIT_DEPTH, sampleRateHz = CD_SAMPLE_RATE))
            }
            if (audio.isNotBlank()) {
                add(StreamCandidate(id, audio.replace(FLAC_PARAM, MP3_PARAM), MIME_MP3, bitrateKbps = MP32_KBPS))
            }
        }
    }

    private suspend fun tracks(limit: Int, filters: HttpUrl.Builder.() -> Unit): List<RemoteTrack> =
        request(limit, filters).mapNotNull { it.toRemote() }

    private suspend fun request(limit: Int, filters: HttpUrl.Builder.() -> Unit): List<JamendoTrack> {
        val clientId = settings.get().jamendoClientId
        if (clientId.isBlank()) throw IOException("Falta el client_id de Jamendo")
        val url = "${config.jamendoApiUrl}/tracks/".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("format", "json")
            .addQueryParameter("limit", "$limit")
            .addQueryParameter("imagesize", IMAGE_SIZE)
            .addQueryParameter("audioformat", "flac")
            .addQueryParameter("include", "musicinfo")
            .apply(filters)
            .build()
        val response = client.getJson(url, JamendoResponse.serializer())
        if (response.headers.status != "success") throw IOException("Jamendo: ${response.headers.errorMessage}")
        return response.results
    }

    private fun JamendoTrack.toRemote(): RemoteTrack? {
        if (audio.isNullOrBlank()) return null
        return RemoteTrack(
            source = TrackSource.JAMENDO,
            sourceId = id,
            title = name,
            artist = artistName.orEmpty(),
            album = albumName.orEmpty(),
            durationMs = duration * MS_PER_SECOND,
            artworkUrl = image?.takeIf { it.isNotBlank() },
            genre = musicInfo?.tags?.genres?.firstOrNull(),
            downloadable = audioDownloadAllowed,
            licenseUrl = licenseUrl,
        )
    }

    internal companion object {
        const val MIME_MP3 = "audio/mpeg"
        const val MIME_FLAC = "audio/flac"
        const val FLAC_PARAM = "format=flac"
        const val MP3_PARAM = "format=mp32"

        /** "mp32" es MP3 VBR de alta calidad; ~192 kbps en promedio. */
        const val MP32_KBPS = 192

        /** Solo acepta ciertos tamaños; con otro (480) rechaza la consulta entera. */
        const val IMAGE_SIZE = "500"
        const val CD_BIT_DEPTH = 16
        const val CD_SAMPLE_RATE = 44_100
    }
}

@Serializable
internal data class JamendoResponse(val headers: JamendoHeaders, val results: List<JamendoTrack> = emptyList())

@Serializable
internal data class JamendoHeaders(val status: String, @SerialName("error_message") val errorMessage: String? = null)

@Serializable
internal data class JamendoTrack(
    val id: String,
    val name: String,
    val duration: Long = 0,
    @SerialName("artist_name") val artistName: String? = null,
    @SerialName("album_name") val albumName: String? = null,
    val image: String? = null,
    val audio: String? = null,
    @SerialName("audiodownload_allowed") val audioDownloadAllowed: Boolean = false,
    @SerialName("license_ccurl") val licenseUrl: String? = null,
    @SerialName("musicinfo") val musicInfo: JamendoMusicInfo? = null,
)

@Serializable
internal data class JamendoMusicInfo(val tags: JamendoTags? = null)

@Serializable
internal data class JamendoTags(val genres: List<String> = emptyList())
