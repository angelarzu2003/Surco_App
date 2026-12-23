package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.engine.streaming.chain.TrackMatcher
import dev.angel.sonora.engine.streaming.net.ApiJson
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.net.get
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/** Letras de [LRCLIB](https://lrclib.net) (abierta, sin clave). */
class LrcLibProvider @Inject constructor(private val client: OkHttpClient) : OnlineLyricsProvider {

    override val source = LyricsSource.LRCLIB

    override suspend fun find(track: Track): FoundLyrics? =
        (exact(track) ?: searched(track))?.let { FoundLyrics(it.syncedLyrics, it.plainLyrics, it.instrumental) }

    /** `/api/get` con título, artista, álbum y duración exactos; sin duración (o más de una hora) contesta 400. */
    private suspend fun exact(track: Track): LrcLibTrack? {
        val seconds = (track.durationMs / MS_PER_SECOND).takeIf { it in 1..MAX_SECONDS } ?: return null
        val url = "$API/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", track.title)
            .addQueryParameter("artist_name", track.artist)
            .apply { if (track.album.isNotBlank()) addQueryParameter("album_name", track.album) }
            .addQueryParameter("duration", "$seconds")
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
        return results
            .filter {
                val durationMs = (it.duration * MS_PER_SECOND).toLong()
                // Una canción en línea que aún no suena puede no traer su duración: se compara por nombre y artista.
                val wantedMs = track.durationMs.takeIf { known -> known > 0 } ?: durationMs
                val reference = RemoteTrack(track.source, "", track.title, track.artist, durationMs = wantedMs)
                TrackMatcher.sameSong(reference, it.trackName, it.artistName, durationMs, TOLERANCE_MS)
            }
            .sortedByDescending { !it.syncedLyrics.isNullOrBlank() }
            .firstOrNull()
    }

    private companion object {
        const val API = "https://lrclib.net/api"
        const val HTTP_NOT_FOUND = 404
        const val MS_PER_SECOND = 1000L
        const val MAX_SECONDS = 3600
        val TOLERANCE_MS = 3.seconds.inWholeMilliseconds

        /** LRCLIB pide identificar la app en el User-Agent. */
        val HEADERS = mapOf("User-Agent" to "Surco/3.0 (app personal; letras sincronizadas)")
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
