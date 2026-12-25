package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.net.getJson
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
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

    private val cache = ArtistCache()
    private val musicBrainzLock = Mutex()
    private var lastMusicBrainzMs = 0L

    override suspend fun similarTo(artist: String, limit: Int): List<String> {
        val key = artist.trim().lowercase()
        if (key.isEmpty() || !network.canStream.value) return emptyList()
        val names = cache[key] ?: fetch(artist)?.also { cache[key] = it }
        return names.orEmpty().take(limit)
    }

    /** null si no respondieron: no se recuerda y se intenta en la próxima actualización. */
    private suspend fun fetch(artist: String): List<String>? = try {
        lookupMbid(artist)?.let { similar(it) } ?: emptyList()
    } catch (e: IOException) {
        Faults.note(ErrorCode.RECO_SIMILAR_ARTISTS, e)
        null
    } catch (e: SerializationException) {
        // Una página en vez de datos (el portal de un Wi-Fi público).
        Faults.note(ErrorCode.RECO_SIMILAR_ARTISTS, e)
        null
    }

    /** MusicBrainz contesta 503 a ratos (muchas veces, 7 de cada 10): un segundo intento y, si no, lo da Deezer. */
    private suspend fun lookupMbid(artist: String): String? = try {
        askMusicBrainz(artist)
    } catch (e: HttpStatusException) {
        if (e.code != HTTP_UNAVAILABLE) throw e
        askMusicBrainz(artist)
    }

    /** MusicBrainz exige ≤ 1 consulta por segundo y un User-Agent que identifique la app. */
    private suspend fun askMusicBrainz(artist: String): String? = musicBrainzLock.withLock {
        // Nunca más que el intervalo: si alguien atrasa la hora del teléfono, la cuenta daba horas de espera.
        val interval = config.musicBrainzMinInterval.inWholeMilliseconds
        delay((lastMusicBrainzMs + interval - clock.nowMs()).coerceIn(0, interval))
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
        const val HTTP_UNAVAILABLE = 503
        val HEADERS = mapOf("User-Agent" to "Surco/3.0 (app personal; recomendaciones)")
    }
}

@Serializable
internal data class MusicBrainzArtists(val artists: List<MusicBrainzArtist> = emptyList())

@Serializable
internal data class MusicBrainzArtist(val id: String, val name: String = "", val score: Int = 0)

@Serializable
internal data class SimilarArtist(@SerialName("artist_mbid") val mbid: String = "", val name: String = "", val score: Int = 0)
