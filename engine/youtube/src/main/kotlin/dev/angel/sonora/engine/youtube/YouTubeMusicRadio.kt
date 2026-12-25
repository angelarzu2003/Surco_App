package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.engine.streaming.net.limitedText
import dev.angel.sonora.engine.streaming.net.read
import dev.angel.sonora.engine.streaming.provider.YouTubeCommon
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * La radio de una canción tal como la arma YouTube Music ("a continuación" de music.youtube.com), leída de su API pública
 * sin cuenta. A diferencia de la de YouTube (NewPipe), dice el artista como se escribe ("Maná", no el canal
 * "OficialMana"), el álbum y si el artista es oficial: su nombre enlaza a una página de artista. Lo que sube un usuario
 * cualquiera ("Enanitos Verdes" de "YTSD Uploads") no enlaza a nada y se descarta.
 */
@Singleton
class YouTubeMusicRadio @Inject constructor(private val client: OkHttpClient) {

    suspend fun radio(videoId: String): List<RemoteTrack> {
        val request = Request.Builder()
            .url(ENDPOINT)
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .post(body(videoId).toString().toRequestBody(JSON_TYPE))
            .build()
        val text = client.newCall(request).read { response ->
            if (!response.isSuccessful) throw IOException("YouTube Music respondió ${response.code}")
            response.limitedText()
        }
        return parse(text, videoId)
    }

    private fun body(videoId: String) = buildJsonObject {
        putJsonObject("context") {
            putJsonObject("client") {
                val locale = Locale.getDefault()
                put("clientName", CLIENT_NAME)
                put("clientVersion", CLIENT_VERSION)
                put("hl", locale.language.ifBlank { "es" })
                put("gl", locale.country.ifBlank { DEFAULT_COUNTRY })
            }
        }
        put("videoId", videoId)
        put("playlistId", "$MUSIC_RADIO$videoId")
        put("isAudioOnly", true)
    }

    internal companion object {
        private const val ORIGIN = "https://music.youtube.com"
        private const val ENDPOINT = "$ORIGIN/youtubei/v1/next?prettyPrint=false"
        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_VERSION = "1.20241127.01.00"
        private const val DEFAULT_COUNTRY = "US"
        private const val MUSIC_RADIO = "RDAMVM"
        private const val ARTIST_PAGE = "MUSIC_PAGE_TYPE_ARTIST"
        private const val ALBUM_PAGE = "MUSIC_PAGE_TYPE_ALBUM"
        private const val SEPARATOR = "•"
        private const val SECONDS_PER_MINUTE = 60L
        private const val MS_PER_SECOND = 1000L
        private val JSON_TYPE = "application/json".toMediaType()
        private val JOINERS = Regex("""^\s*(&|,|y|and|x|feat\.?|ft\.?)\s*$""", RegexOption.IGNORE_CASE)

        /**
         * "Hips Don't Lie Originally Performed By Shakira (Tribute Version)" de "New Tribute Kings": también tienen página
         * de artista en YouTube Music, pero son copias de la canción de otro (prueba del 06/12).
         */
        private val COVER = Regex(
            """\b(tribute|karaoke|originally performed by|in the style of|made famous by|instrumental version)\b""",
            RegexOption.IGNORE_CASE,
        )

        /** Las canciones de la radio, sin la canción misma ni lo que no es de un artista oficial. */
        fun parse(text: String, seedId: String): List<RemoteTrack> {
            val items = mutableListOf<JsonObject>()
            collect(Json.parseToJsonElement(text), items)
            return items.mapNotNull { toRemote(it) }
                .filter { it.sourceId != seedId && !COVER.containsMatchIn(it.title) && !COVER.containsMatchIn(it.artist) }
                .distinctBy { it.sourceId }
        }

        private fun collect(element: JsonElement, into: MutableList<JsonObject>) {
            when (element) {
                is JsonObject -> {
                    (element["playlistPanelVideoRenderer"] as? JsonObject)?.let(into::add)
                    element.values.forEach { collect(it, into) }
                }

                is JsonArray -> element.forEach { collect(it, into) }

                else -> Unit
            }
        }

        private fun toRemote(item: JsonObject): RemoteTrack? {
            val videoId = item.string("videoId") ?: return null
            val title = runs(item["title"]).joinToString("") { it.text }.trim()
            val byline = runs(item["longBylineText"])
            val credits = byline.takeWhile { it.text.trim() != SEPARATOR }
            val artists = credits.filter { it.pageType == ARTIST_PAGE }.map { it.text.trim() }.filter { it.isNotEmpty() }
            if (title.isEmpty() || artists.isEmpty()) return null
            // Solo nombres: "Bad Bunny", " & ", "Jhay Cortez" → "Bad Bunny feat. Jhay Cortez" (como en el resto de la app).
            // Lo que enlaza a un artista es un nombre aunque parezca una unión: la banda "X" dejaba la radio sin nada.
            val names = credits.filter { it.pageType == ARTIST_PAGE || !JOINERS.matches(it.text) }.map { it.text.trim() }
                .filter { it.isNotEmpty() }
            val artist = names.first() + names.drop(1).takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = " feat. ").orEmpty()
            return RemoteTrack(
                source = TrackSource.YOUTUBE,
                sourceId = videoId,
                title = title,
                artist = artist,
                album = byline.firstOrNull { it.pageType == ALBUM_PAGE }?.text?.trim().orEmpty(),
                durationMs = duration(runs(item["lengthText"]).joinToString("") { it.text }),
                artworkUrl = YouTubeCommon.largerThumbnail(thumbnail(item)),
                official = true,
            )
        }

        /** "4:11" o "1:02:03" → milisegundos; 0 si no viene. */
        private fun duration(text: String): Long = text.trim().split(':').mapNotNull { it.toLongOrNull() }
            .takeIf { it.isNotEmpty() }
            ?.fold(0L) { total, part -> total * SECONDS_PER_MINUTE + part }
            ?.times(MS_PER_SECOND) ?: 0L

        private fun thumbnail(item: JsonObject): String? = (item["thumbnail"] as? JsonObject)
            ?.get("thumbnails")?.let { it as? JsonArray }
            ?.lastOrNull()?.let { it as? JsonObject }?.string("url")

        private class Run(val text: String, val pageType: String?)

        private fun runs(element: JsonElement?): List<Run> = ((element as? JsonObject)?.get("runs") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .map { run ->
                val page = (run["navigationEndpoint"] as? JsonObject)
                    ?.obj("browseEndpoint")
                    ?.obj("browseEndpointContextSupportedConfigs")
                    ?.obj("browseEndpointContextMusicConfig")
                    ?.string("pageType")
                Run(run.string("text").orEmpty(), page)
            }

        private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}
