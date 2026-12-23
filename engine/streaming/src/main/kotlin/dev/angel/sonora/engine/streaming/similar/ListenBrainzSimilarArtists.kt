package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.net.getJson
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Artistas similares (plan: "ListenBrainz artistas similares"): MusicBrainz convierte el nombre en su MBID y
 * ListenBrainz responde con los artistas que la gente escucha en las mismas sesiones. Ambos son abiertos y sin
 * clave; solo viaja el nombre del artista. Las respuestas se recuerdan en memoria mientras la app vive.
 */
@Singleton
class ListenBrainzSimilarArtists @Inject constructor(
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val network: NetworkStatus,
    private val clock: Clock,
) : SimilarArtistsSource {

    /** LRU pequeño en memoria (orden de acceso). */
    private val cache = object : LinkedHashMap<String, List<String>>(CACHE_ENTRIES, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > CACHE_ENTRIES
    }
    private val musicBrainzLock = Mutex()
    private var lastMusicBrainzMs = 0L

    override suspend fun similarTo(artist: String, limit: Int): List<String> {
        val key = artist.trim().lowercase()
        if (key.isEmpty() || !network.canStream.value) return emptyList()
        val names = synchronized(cache) { cache[key] } ?: fetch(artist)?.also { remember(key, it) }
        return names.orEmpty().take(limit)
    }

    /** null si no respondieron: no se recuerda y se intenta en la próxima actualización. */
    private suspend fun fetch(artist: String): List<String>? = try {
        lookupMbid(artist)?.let { similar(it) } ?: emptyList()
    } catch (e: IOException) {
        Faults.note(ErrorCode.RECO_SIMILAR_ARTISTS, e)
        null
    }

    private fun remember(key: String, names: List<String>) {
        synchronized(cache) { cache[key] = names }
    }

    /** MusicBrainz exige ≤ 1 consulta por segundo y un User-Agent que identifique la app. */
    private suspend fun lookupMbid(artist: String): String? = musicBrainzLock.withLock {
        val wait = lastMusicBrainzMs + config.musicBrainzMinInterval.inWholeMilliseconds - clock.nowMs()
        if (wait > 0) delay(wait)
        lastMusicBrainzMs = clock.nowMs()
        val url = "${config.musicBrainzApiUrl}/artist".toHttpUrl().newBuilder()
            .addQueryParameter("query", "artist:\"${artist.replace("\"", "")}\"")
            .addQueryParameter("fmt", "json")
            .addQueryParameter("limit", "1")
            .build()
        val result = client.getJson(url, MusicBrainzArtists.serializer(), HEADERS)
        result.artists.firstOrNull()?.takeIf { it.score >= config.musicBrainzMinScore }?.id
    }

    private suspend fun similar(mbid: String): List<String> {
        val url = "${config.listenBrainzLabsUrl}/similar-artists/json".toHttpUrl().newBuilder()
            .addQueryParameter("artist_mbids", mbid)
            .addQueryParameter("algorithm", config.similarArtistsAlgorithm)
            .build()
        return client.getJson(url, ListSerializer(SimilarArtist.serializer()), HEADERS)
            .sortedByDescending { it.score }
            .map { it.name }
            .filter { it.isNotBlank() }
            .distinct()
    }

    private companion object {
        const val CACHE_ENTRIES = 64
        const val LOAD_FACTOR = 0.75f
        val HEADERS = mapOf("User-Agent" to "Surco/2.0 (app personal; recomendaciones)")
    }
}

@Serializable
internal data class MusicBrainzArtists(val artists: List<MusicBrainzArtist> = emptyList())

@Serializable
internal data class MusicBrainzArtist(val id: String, val name: String = "", val score: Int = 0)

@Serializable
internal data class SimilarArtist(@SerialName("artist_mbid") val mbid: String = "", val name: String = "", val score: Int = 0)
