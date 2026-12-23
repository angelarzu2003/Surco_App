package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.repository.ArtistGenreSource
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.engine.streaming.net.getJson
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * El género de un artista para la música sin etiqueta:
 * 1. Last.fm (`artist.getTopTags`): las etiquetas que más le pone la gente ("reggaeton", "corridos", "anime"); se
 *    dejan fuera las que no son géneros ("seen live", "female vocalists", "mexican").
 * 2. Si no hay clave de Last.fm o no lo conoce, iTunes (`entity=musicArtist`): su género principal ("Latin", "Rock").
 * Solo viaja el nombre del artista. null si nadie lo conoce o no hay red.
 */
@Singleton
class OnlineArtistGenres @Inject constructor(
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val settings: CurrentSettings,
    private val network: NetworkStatus,
) : ArtistGenreSource {

    override suspend fun genreOf(artist: String): String? {
        if (artist.isBlank() || !network.canStream.value) return null
        return guarded { lastFm(artist) } ?: guarded { itunes(artist) }
    }

    private suspend fun lastFm(artist: String): String? {
        val apiKey = settings.get().lastFmApiKey.ifBlank { config.lastFmBuiltInKey }
        if (apiKey.isBlank()) return null
        val url = config.lastFmApiUrl.toHttpUrl().newBuilder()
            .addQueryParameter("method", "artist.gettoptags")
            .addQueryParameter("artist", artist)
            .addQueryParameter("autocorrect", "1")
            .addQueryParameter("api_key", apiKey)
            .addQueryParameter("format", "json")
            .build()
        val tags = client.getJson(url, LastFmTopTagsResponse.serializer()).toptags?.tag.orEmpty()
        return genreTags(tags.map { it.name to it.count }).takeIf { it.isNotEmpty() }?.joinToString(", ")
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

    private suspend fun guarded(block: suspend () -> String?): String? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Una fuente caída o una respuesta rara: se prueba la otra (o se pregunta otro día).
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.RECO_GENRES, e)
        null
    }

    internal companion object {
        /** Las 3 etiquetas más usadas que parecen género, con al menos este peso (Last.fm las da de 0 a 100). */
        const val MAX_TAGS = 3
        const val MIN_TAG_COUNT = 10
        private const val ITUNES_RESULTS = 5

        /** Etiquetas de Last.fm que no dicen el género: lugares, voces, décadas, opiniones. */
        private val NOT_GENRE = Regex(
            "^(seen live|favou?rites?|female vocalists?|male vocalists?|vocalists?|singer-songwriter|beautiful|awesome|" +
                "love|\\d{2,4}s?|american|mexican|mexico|argentina|argentinian|spanish|español|espanol|colombian|" +
                "chilean|puerto rican|british|uk|usa|japanese|korean|brazilian|latino americano|all|under 2000 listeners)$",
            RegexOption.IGNORE_CASE,
        )

        fun genreTags(tags: List<Pair<String, Int>>): List<String> = tags
            .filter { (name, count) -> count >= MIN_TAG_COUNT && name.isNotBlank() && !NOT_GENRE.matches(name.trim()) }
            .sortedByDescending { it.second }
            .map { it.first.trim().lowercase() }
            .distinct()
            .take(MAX_TAGS)
    }
}

@Serializable
internal data class LastFmTopTagsResponse(val toptags: LastFmTopTags? = null)

@Serializable
internal data class LastFmTopTags(val tag: List<LastFmTag> = emptyList())

@Serializable
internal data class LastFmTag(val name: String = "", val count: Int = 0)

@Serializable
internal data class ItunesArtistSearch(val results: List<ItunesArtist> = emptyList())

@Serializable
internal data class ItunesArtist(val artistName: String = "", val primaryGenreName: String? = null)
