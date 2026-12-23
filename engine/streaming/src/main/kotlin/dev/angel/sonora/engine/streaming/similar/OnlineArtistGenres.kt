package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.repository.ArtistGenreSource
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.engine.streaming.net.getJson
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * El género de un artista según iTunes (`entity=musicArtist`): el principal ("Latin", "Rock"). Solo viaja el nombre del
 * artista. null si no lo conoce.
 */
@Singleton
class OnlineArtistGenres @Inject constructor(
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val network: NetworkStatus,
) : ArtistGenreSource {

    override suspend fun genreOf(artist: String): String? {
        if (artist.isBlank()) return null
        if (!network.canStream.value) throw IOException("Sin conexión")
        return itunes(artist)
    }

    private suspend fun itunes(artist: String): String? {
        val url = config.itunesSearchUrl.toHttpUrl().newBuilder()
            .addQueryParameter("term", artist)
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "musicArtist")
            .addQueryParameter("limit", "$ITUNES_RESULTS")
            .build()
        val wanted = artist.trim().lowercase()
        return client.getJson(url, ItunesArtistSearch.serializer()).results
            .firstOrNull { it.artistName.trim().lowercase() == wanted }
            ?.primaryGenreName
            ?.takeIf { it.isNotBlank() }
    }

    private companion object {
        const val ITUNES_RESULTS = 5
    }
}

@Serializable
internal data class ItunesArtistSearch(val results: List<ItunesArtist> = emptyList())

@Serializable
internal data class ItunesArtist(val artistName: String = "", val primaryGenreName: String? = null)
