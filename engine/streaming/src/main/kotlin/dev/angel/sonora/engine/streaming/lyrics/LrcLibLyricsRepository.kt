package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.domain.model.CachedLyrics
import dev.angel.sonora.core.domain.model.LrcParser
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.EmbeddedLyricsSource
import dev.angel.sonora.core.domain.repository.LyricsCache
import dev.angel.sonora.core.domain.repository.LyricsRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.chain.TrackMatcher
import dev.angel.sonora.engine.streaming.net.ApiJson
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.net.get
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Letras de [LRCLIB](https://lrclib.net) (abierta, sin clave). Se guardan en Room para verlas sin red; si no hay
 * letra se recuerda una semana para no preguntar cada vez que suena.
 */
@Singleton
class LrcLibLyricsRepository @Inject constructor(
    private val client: OkHttpClient,
    private val cache: LyricsCache,
    private val network: NetworkStatus,
    private val clock: Clock,
    private val embedded: EmbeddedLyricsSource,
) : LyricsRepository {

    override suspend fun get(track: Track): Lyrics? {
        val cached = cache.get(track.id)
        if (cached?.found == true) return cached.toLyrics()
        val askLrcLib = cached == null || clock.nowMs() - cached.fetchedAtMs > RETRY_MISSING.inWholeMilliseconds

        // Primero la letra que trae el propio archivo: funciona sin red, es la que eligió quien lo etiquetó y se
        // vuelve a mirar aunque antes no hubiera letra (leerla es local y el archivo pudo re-etiquetarse).
        val entry = fromFile(track) ?: if (askLrcLib && network.canStream.value) fromLrcLib(track) else null
        return (entry ?: cached)?.toLyrics()
    }

    private suspend fun fromFile(track: Track): CachedLyrics? {
        val text = embedded.read(track) ?: return null
        val synced = text.takeIf { LrcParser.parse(it).isNotEmpty() }
        val plain = text.takeIf { synced == null }
        val entry = CachedLyrics(synced, plain, instrumental = false, found = true, clock.nowMs(), LyricsSource.EMBEDDED)
        cache.put(track.id, entry)
        return entry
    }

    /** `null` si LRCLIB no respondió: no se guarda nada y se intentará la próxima vez. */
    private suspend fun fromLrcLib(track: Track): CachedLyrics? {
        val found = try {
            exact(track) ?: searched(track)
        } catch (_: IOException) {
            return null
        }
        val entry = found?.let { CachedLyrics(it.syncedLyrics, it.plainLyrics, it.instrumental, found = true, clock.nowMs()) }
            ?: CachedLyrics(null, null, instrumental = false, found = false, fetchedAtMs = clock.nowMs())
        cache.put(track.id, entry)
        return entry
    }

    /** `/api/get` con título, artista, álbum y duración exactos. */
    private suspend fun exact(track: Track): LrcLibTrack? {
        val url = "$API/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", track.title)
            .addQueryParameter("artist_name", track.artist)
            .apply { if (track.album.isNotBlank()) addQueryParameter("album_name", track.album) }
            .addQueryParameter("duration", "${track.durationMs / MS_PER_SECOND}")
            .build()
        return try {
            ApiJson.decodeFromString(LrcLibTrack.serializer(), client.get(url, HEADERS))
        } catch (e: HttpStatusException) {
            if (e.code == HTTP_NOT_FOUND) null else throw e
        }
    }

    /** `/api/search` y la mejor coincidencia (mismo título y artista, ±3 s), con letra sincronizada si hay. */
    private suspend fun searched(track: Track): LrcLibTrack? {
        val url = "$API/search".toHttpUrl().newBuilder().addQueryParameter("q", "${track.artist} ${track.title}".trim()).build()
        val results = ApiJson.decodeFromString(ListSerializer(LrcLibTrack.serializer()), client.get(url, HEADERS))
        val reference = RemoteTrack(track.source, "", track.title, track.artist, durationMs = track.durationMs)
        return results
            .filter { TrackMatcher.sameSong(reference, it.trackName, it.artistName, (it.duration * MS_PER_SECOND).toLong(), TOLERANCE_MS) }
            .sortedByDescending { !it.syncedLyrics.isNullOrBlank() }
            .firstOrNull()
    }

    private fun CachedLyrics.toLyrics(): Lyrics? {
        if (!found) return null
        return Lyrics(synced = syncedLrc?.let(LrcParser::parse).orEmpty(), plain = plain, instrumental = instrumental, source = source)
    }

    private companion object {
        const val API = "https://lrclib.net/api"
        const val HTTP_NOT_FOUND = 404
        const val MS_PER_SECOND = 1000L
        val TOLERANCE_MS = 3.seconds.inWholeMilliseconds
        val RETRY_MISSING = 7.days

        /** LRCLIB pide identificar la app en el User-Agent. */
        val HEADERS = mapOf("User-Agent" to "Sonora/0.1 (app personal; letras sincronizadas)")
    }
}

@Serializable
internal data class LrcLibTrack(
    val trackName: String = "",
    val artistName: String = "",
    val duration: Double = 0.0,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
)
