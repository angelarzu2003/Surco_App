package dev.angel.sonora.feature.tidal

import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import kotlin.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Búsqueda por la API pública (`openapi.tidal.com/v2`, formato JSON:API). */
class ApiTidalCatalog @Inject constructor(private val tidal: SdkTidal) : TidalCatalog {

    private val client = OkHttpClient()
    private var country: String? = null

    override suspend fun search(query: String): Result<List<TidalTrack>> = withContext(Dispatchers.IO) {
        try {
            val token = tidal.token() ?: throw IOException("sin sesión")
            val where = country ?: countryOf(get("$API/users/me", token)).also { country = it }
            val url = "$API/searchResults".toHttpUrl().newBuilder()
                .addQueryParameter("filter[query]", query)
                .addQueryParameter("countryCode", where)
                .addQueryParameter("include", "tracks,tracks.artists,tracks.albums.coverArt")
                .build()
            Result.success(parseTidalTracks(get(url.toString(), token)))
        } catch (error: IOException) {
            Result.failure(error)
        } catch (error: SerializationException) {
            Result.failure(error)
        }
    }

    private fun get(url: String, token: String): String {
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").header("Accept", JSON_API).build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("TIDAL respondió ${response.code}")
            response.body.string()
        }
    }

    private fun countryOf(body: String): String =
        Json.parseToJsonElement(body).obj("data")?.obj("attributes")?.text("country") ?: Locale.getDefault().country.ifBlank { "US" }

    private companion object {
        const val API = "https://openapi.tidal.com/v2"
        const val JSON_API = "application/vnd.api+json"
    }
}

/** Las canciones de una respuesta JSON:API, en el orden de la búsqueda. Lo que venga incompleto se salta. */
internal fun parseTidalTracks(body: String): List<TidalTrack> {
    val root = Json.parseToJsonElement(body)
    val included = root.list("included").filterIsInstance<JsonObject>().associateBy { it.text("type") to it.text("id") }
    fun related(of: JsonObject, name: String): List<JsonObject> =
        of.obj("relationships")?.obj(name)?.list("data").orEmpty().mapNotNull { included[it.text("type") to it.text("id")] }

    val results = root.list("data").filterIsInstance<JsonObject>().ifEmpty { listOfNotNull(root.obj("data")) }
    return results.flatMap { related(it, "tracks") }.mapNotNull { track ->
        val info = track.obj("attributes") ?: return@mapNotNull null
        val title = info.text("title") ?: return@mapNotNull null
        val cover = related(track, "albums").firstOrNull()?.let { related(it, "coverArt").firstOrNull() }
        TidalTrack(
            id = track.text("id") ?: return@mapNotNull null,
            title = info.text("version")?.let { "$title ($it)" } ?: title,
            artist = related(track, "artists").mapNotNull { it.obj("attributes")?.text("name") }.joinToString(", "),
            durationMs = info.text("duration")?.let(Duration::parseIsoStringOrNull)?.inWholeMilliseconds ?: 0L,
            artworkUrl = coverUrl(cover?.obj("attributes")?.list("files").orEmpty()),
        )
    }.distinctBy { it.id }
}

/** La portada más chica que se ve bien en la lista; si ninguna dice su tamaño, la primera. */
private fun coverUrl(files: List<JsonElement>): String? {
    val sized = files.mapNotNull { file -> file.text("href")?.let { it to (file.obj("meta")?.text("width")?.toIntOrNull() ?: 0) } }
    return (sized.filter { it.second >= COVER_MIN_PX }.minByOrNull { it.second } ?: sized.firstOrNull())?.first
}

private fun JsonElement.obj(name: String): JsonObject? = (this as? JsonObject)?.get(name) as? JsonObject

private fun JsonElement.list(name: String): List<JsonElement> = ((this as? JsonObject)?.get(name) as? JsonArray).orEmpty()

private fun JsonElement.text(name: String): String? = ((this as? JsonObject)?.get(name) as? JsonPrimitive)?.contentOrNull

private const val COVER_MIN_PX = 300
