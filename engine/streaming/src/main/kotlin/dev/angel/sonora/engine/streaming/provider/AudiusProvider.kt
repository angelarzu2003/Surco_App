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
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * [Audius](https://docs.audius.org/api): catálogo abierto de artistas independientes. Sin clave
 * (plan gratuito: 10 req/s); el audio es MP3 320 kbps con URL firmada.
 */
@Singleton
class AudiusProvider @Inject constructor(private val client: OkHttpClient, private val config: StreamingConfig) : SourceProvider {

    override val id = ProviderId.AUDIUS

    override fun isEnabled(settings: StreamingSettings) = settings.audiusEnabled

    override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
        val url = api("tracks/search").addQueryParameter("query", query).addQueryParameter("limit", "$limit").build()
        return client.getJson(url, AudiusList.serializer()).data.mapNotNull { it.toRemote() }
    }

    override suspend fun trending(genre: ExploreGenre?, limit: Int): List<RemoteTrack> {
        val url = api("tracks/trending")
            .addQueryParameter("time", "week")
            .addQueryParameter("limit", "$limit")
            .apply { genre?.audiusGenre?.let { addQueryParameter("genre", it) } }
            .build()
        return client.getJson(url, AudiusList.serializer()).data.mapNotNull { it.toRemote() }
    }

    override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> {
        // no_redirect devuelve la URL firmada en vez de redirigir: así se guarda y se sabe cuándo caduca.
        val url = api("tracks/${track.sourceId}/stream").addQueryParameter("no_redirect", "true").build()
        val streamUrl = client.getJson(url, AudiusString.serializer()).data
        return listOf(
            StreamCandidate(
                provider = id,
                url = streamUrl,
                mimeType = MIME_MP3,
                bitrateKbps = STREAM_KBPS,
                expiresAtMs = System.currentTimeMillis() + URL_LIFETIME_S * MS_PER_SECOND,
            ),
        )
    }

    private fun api(path: String): HttpUrl.Builder = "${config.audiusApiUrl}/v1/$path".toHttpUrl().newBuilder()
        .addQueryParameter("app_name", config.audiusAppName)

    private fun AudiusTrack.toRemote(): RemoteTrack? {
        // Las que el artista ocultó o no se pueden escuchar sin pagar no sirven aquí.
        if (isStreamable == false || access?.stream == false || user?.isDeactivated == true) return null
        if (user?.isVerified != true && AudiusReuploads.isReupload(title, user?.name.orEmpty())) return null
        return RemoteTrack(
            source = TrackSource.AUDIUS,
            sourceId = id,
            title = title,
            artist = user?.name.orEmpty(),
            durationMs = duration * MS_PER_SECOND,
            artworkUrl = artwork?.medium ?: artwork?.large ?: artwork?.small,
            genre = genre?.takeIf { it.isNotBlank() },
            downloadable = isDownloadable == true,
            official = user?.isVerified == true,
        )
    }

    internal companion object {
        const val MIME_MP3 = "audio/mpeg"
        const val STREAM_KBPS = 320

        /** Las firmas de Audius duran bastante más; una hora deja margen y se renueva antes. */
        const val URL_LIFETIME_S = 3600L
    }
}

@Serializable
internal data class AudiusList(val data: List<AudiusTrack> = emptyList())

@Serializable
internal data class AudiusString(val data: String)

@Serializable
internal data class AudiusTrack(
    val id: String,
    val title: String,
    val duration: Long = 0,
    val genre: String? = null,
    val artwork: AudiusArtwork? = null,
    val user: AudiusUser? = null,
    @SerialName("is_streamable") val isStreamable: Boolean? = null,
    @SerialName("is_downloadable") val isDownloadable: Boolean? = null,
    val access: AudiusAccess? = null,
)

@Serializable
internal data class AudiusArtwork(
    @SerialName("150x150") val small: String? = null,
    @SerialName("480x480") val medium: String? = null,
    @SerialName("1000x1000") val large: String? = null,
)

@Serializable
internal data class AudiusUser(
    val name: String? = null,
    @SerialName("is_deactivated") val isDeactivated: Boolean? = null,
    @SerialName("is_verified") val isVerified: Boolean? = null,
)

/**
 * En Audius cualquiera sube lo que quiera: abundan los videos de YouTube resubidos por otra persona ("Bad Bunny - Tití Me
 * Preguntó Official Video Un Verano Sin Ti" de la cuenta "Roberto", "… (320 kbps)", "…_ca48oMV59LU"). De una cuenta sin
 * verificar se descarta lo que se anuncia como el video, el audio o la letra oficial, y lo titulado "Artista - Canción"
 * cuando ese artista no es quien lo subió (salvo que sea su remix, edit, versión o mashup: eso sí es suyo).
 */
internal object AudiusReuploads {
    private val RIPPED = Regex(
        """\b(official (music )?(video|audio)|video oficial|audio oficial|lyrics?|letra|\d{3} ?kbps)\b|_[A-Za-z0-9_-]{11}$""",
        RegexOption.IGNORE_CASE,
    )
    private val OWN_WORK = Regex(
        """\b(remix|rmx|edit|bootleg|flip|mashup|cover|version|versi[oó]n|refix|rework|vip|mix|blend)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val DASH = Regex("""\s[-–—]\s""")
    private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")

    fun isReupload(title: String, uploader: String): Boolean {
        if (RIPPED.containsMatchIn(title)) return true
        val parts = title.split(DASH, limit = 2)
        if (parts.size < 2 || OWN_WORK.containsMatchIn(title)) return false
        val credited = key(parts[0])
        val who = key(uploader)
        return credited.isNotEmpty() && who.isNotEmpty() && !credited.contains(who) && !who.contains(credited) &&
            !key(parts[1]).contains(who)
    }

    private fun key(text: String) = text.lowercase().replace(NOT_WORD, "")
}

@Serializable
internal data class AudiusAccess(val stream: Boolean? = null, val download: Boolean? = null)
