package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import dev.angel.sonora.engine.streaming.net.getJson
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Artistas similares de Last.fm (`artist.getSimilar`): con la clave que el usuario escribe en Ajustes (cifrada y apagada
 * en dispositivos no confiables) o, si no hay, la que Sonora trae de la compilación. Solo viaja el nombre del artista.
 */
@Singleton
class LastFmSimilarArtists @Inject constructor(
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val settings: CurrentSettings,
    private val network: NetworkStatus,
) : SimilarArtistsSource {

    private val cache = object : LinkedHashMap<String, List<String>>(CACHE_ENTRIES, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > CACHE_ENTRIES
    }

    override suspend fun similarTo(artist: String, limit: Int): List<String> {
        val key = artist.trim().lowercase()
        val apiKey = settings.get().lastFmApiKey.ifBlank { config.lastFmBuiltInKey }
        if (key.isEmpty() || apiKey.isBlank() || !network.canStream.value) return emptyList()
        synchronized(cache) { cache[key] }?.let { return it.take(limit) }
        val names = try {
            fetch(artist, apiKey)
        } catch (e: IOException) {
            Faults.note(ErrorCode.RECO_SIMILAR_ARTISTS, e)
            return emptyList()
        }
        synchronized(cache) { cache[key] = names }
        return names.take(limit)
    }

    private suspend fun fetch(artist: String, apiKey: String): List<String> {
        val url = config.lastFmApiUrl.toHttpUrl().newBuilder()
            .addQueryParameter("method", "artist.getsimilar")
            .addQueryParameter("artist", artist)
            .addQueryParameter("autocorrect", "1")
            .addQueryParameter("limit", MAX_RESULTS.toString())
            .addQueryParameter("api_key", apiKey)
            .addQueryParameter("format", "json")
            .build()
        return client.getJson(url, LastFmSimilarResponse.serializer())
            .similarartists?.artist.orEmpty()
            .sortedByDescending { it.match.toFloatOrNull() ?: 0f }
            .map { it.name }
            .filter { it.isNotBlank() }
    }

    private companion object {
        const val CACHE_ENTRIES = 64
        const val LOAD_FACTOR = 0.75f
        const val MAX_RESULTS = 30
    }
}

/** Primero ListenBrainz (abierto, sin clave); si no conoce al artista, Last.fm cuando hay clave. */
@Singleton
class CombinedSimilarArtists @Inject constructor(
    private val listenBrainz: ListenBrainzSimilarArtists,
    private val lastFm: LastFmSimilarArtists,
) : SimilarArtistsSource {
    override suspend fun similarTo(artist: String, limit: Int): List<String> =
        listenBrainz.similarTo(artist, limit).ifEmpty { lastFm.similarTo(artist, limit) }
}

@Serializable
internal data class LastFmSimilarResponse(val similarartists: LastFmSimilarList? = null)

@Serializable
internal data class LastFmSimilarList(val artist: List<LastFmArtist> = emptyList())

@Serializable
internal data class LastFmArtist(val name: String = "", val match: String = "0")
