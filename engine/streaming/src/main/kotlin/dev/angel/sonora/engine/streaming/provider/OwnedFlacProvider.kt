package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.net.getJson
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/** Usa el catálogo propio cuando está configurado; si no, busca en el sitio FLAC integrado. */
@Singleton
class OwnedFlacProvider @Inject constructor(
    private val client: OkHttpClient,
    private val settings: CurrentSettings,
    private val finder: FlacMusicFinder,
) : SourceProvider {

    override val id = ProviderId.OWNED_FLAC

    override val searchTimeout: Duration = 30.seconds

    @Suppress("UNUSED_PARAMETER")
    override fun isEnabled(settings: StreamingSettings): Boolean = true

    override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
        if (!settings.get().ownedFlacCatalogReady) {
            return withContext(Dispatchers.IO) { finder.search(query).take(limit) }
        }
        val response = client.getJson(
            endpoint("search") { addQueryParameter("q", query).addQueryParameter("limit", "$limit") },
            OwnedSearch.serializer(),
        )
        return response.items.mapNotNull { item -> item.toRemote() }
    }

    override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> {
        if (!settings.get().ownedFlacCatalogReady) {
            if (!finder.isFinderTrack(track.sourceId)) throw IOException("La pista FLAC no pertenece al buscador")
            val result = withContext(Dispatchers.IO) { finder.resolve(track) }
            return listOf(
                StreamCandidate(
                    provider = id,
                    url = result.directUrl,
                    mimeType = MIME_FLAC,
                    sampleRateHz = result.meta?.sampleRateHz,
                    bitDepth = result.meta?.bitsPerSample,
                    sizeBytes = result.sizeBytes.takeIf { it > 0 },
                ),
            )
        }
        val result = client.getJson(endpoint("resolve") { addQueryParameter("id", track.sourceId) }, OwnedResolve.serializer())
        val path = result.path.takeIf(::safeMediaPath) ?: throw IOException("El catálogo devolvió una ruta FLAC inválida")
        return listOf(
            StreamCandidate(
                provider = id,
                url = base().newBuilder().addPathSegments(path).build().toString(),
                mimeType = MIME_FLAC,
                sampleRateHz = result.sampleRateHz,
                bitDepth = result.bitDepth,
                sizeBytes = result.sizeBytes,
            ),
        )
    }

    private suspend fun base(): HttpUrl = settings.get().ownedFlacCatalogUrl.toHttpUrlOrNull()
        ?: throw IOException("La URL del catálogo FLAC propio no es válida")

    private suspend fun endpoint(path: String, query: HttpUrl.Builder.() -> Unit): HttpUrl =
        base().newBuilder().addPathSegment("v1").addPathSegment(path).apply(query).build()

    private fun OwnedItem.toRemote(): RemoteTrack? = id.takeIf { it.isNotBlank() }?.let {
        RemoteTrack(
            source = TrackSource.OWNED_FLAC,
            sourceId = it,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUrl = artworkUrl,
            genre = genre,
            downloadable = true,
        )
    }

    private companion object {
        const val MIME_FLAC = "audio/flac"

        /** No se aceptan URL externas ni saltos de directorio: el audio debe ser del catálogo configurado. */
        fun safeMediaPath(path: String): Boolean =
            path.startsWith("media/") && path.endsWith(".flac", ignoreCase = true) && !path.contains("..") && !path.contains("://")
    }
}

@Serializable
internal data class OwnedSearch(val items: List<OwnedItem> = emptyList())

@Serializable
internal data class OwnedItem(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0,
    val artworkUrl: String? = null,
    val genre: String? = null,
)

@Serializable
internal data class OwnedResolve(
    val path: String = "",
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val sizeBytes: Long? = null,
)
