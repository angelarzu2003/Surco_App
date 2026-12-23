package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.ArtistNames
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import dev.angel.sonora.engine.streaming.net.getJson
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Artistas parecidos de Deezer: abierto y sin clave; solo viaja el nombre del artista. Sustituye a Last.fm, que desde el
 * 1/12/2026 contesta 403 ("Pro Required") a las claves cuyo dueño no paga la suscripción.
 */
@Singleton
class DeezerSimilarArtists @Inject constructor(
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val network: NetworkStatus,
) : SimilarArtistsSource {

    private val cache = ArtistCache()

    override suspend fun similarTo(artist: String, limit: Int): List<String> {
        val key = ArtistNames.key(artist)
        if (key.isEmpty() || !network.canStream.value) return emptyList()
        val names = cache[key] ?: fetch(artist, key)?.also { cache[key] = it }
        return names.orEmpty().take(limit)
    }

    /** null si no contestó: no se recuerda y se vuelve a preguntar. */
    private suspend fun fetch(artist: String, key: String): List<String>? = try {
        idOf(artist, key)?.let { related(it) }.orEmpty()
    } catch (e: IOException) {
        Faults.note(ErrorCode.RECO_SIMILAR_ARTISTS, e)
        null
    } catch (e: SerializationException) {
        Faults.note(ErrorCode.RECO_SIMILAR_ARTISTS, e)
        null
    }

    /** Solo el artista con ese mismo nombre: los parecidos de otro no sirven. */
    private suspend fun idOf(artist: String, key: String): Long? {
        val url = "${config.deezerApiUrl}/search/artist".toHttpUrl().newBuilder()
            .addQueryParameter("q", artist)
            .addQueryParameter("limit", "$MAX_MATCHES")
            .build()
        return ask(url).firstOrNull { ArtistNames.key(it.name) == key }?.id
    }

    private suspend fun related(id: Long): List<String> {
        val url = "${config.deezerApiUrl}/artist/$id/related".toHttpUrl().newBuilder()
            .addQueryParameter("limit", "$MAX_RESULTS")
            .build()
        return ask(url).map { it.name }.filter { it.isNotBlank() }.distinct()
    }

    /** Deezer responde 200 con {"error":…} cuando se pasa del límite: eso es "no se pudo", no "no existe". */
    private suspend fun ask(url: HttpUrl): List<DeezerPerson> {
        val response = client.getJson(url, PEOPLE)
        response.error?.let { throw IOException("Deezer: ${it.message}") }
        return response.data
    }

    private companion object {
        const val MAX_MATCHES = 5
        const val MAX_RESULTS = 30
        val PEOPLE: DeserializationStrategy<DeezerPeople> = DeezerPeople.serializer()
    }
}

/** Primero ListenBrainz; si no conoce al artista o no contesta (MusicBrainz se satura seguido), Deezer. */
@Singleton
class CombinedSimilarArtists @Inject constructor(
    private val listenBrainz: ListenBrainzSimilarArtists,
    private val deezer: DeezerSimilarArtists,
) : SimilarArtistsSource {
    override suspend fun similarTo(artist: String, limit: Int): List<String> =
        listenBrainz.similarTo(artist, limit).ifEmpty { deezer.similarTo(artist, limit) }
}

@Serializable
internal data class DeezerPeople(val data: List<DeezerPerson> = emptyList(), val error: DeezerProblem? = null)

@Serializable
internal data class DeezerPerson(val id: Long = 0, val name: String = "")

@Serializable
internal data class DeezerProblem(val message: String = "")
