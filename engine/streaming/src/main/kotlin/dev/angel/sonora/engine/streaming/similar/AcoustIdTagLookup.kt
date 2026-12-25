package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.AcousticFingerprint
import dev.angel.sonora.core.domain.model.InvalidTagKeyException
import dev.angel.sonora.core.domain.model.TagSuggestion
import dev.angel.sonora.core.domain.streaming.TagLookup
import dev.angel.sonora.engine.streaming.net.ApiJson
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.net.limitedText
import dev.angel.sonora.engine.streaming.net.read
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * AcoustID (`/v2/lookup`): de la huella Chromaprint a las grabaciones de MusicBrainz que suenan igual. Va por POST
 * porque la huella de 2 minutos no cabe cómoda en una URL. Solo viajan la huella y la duración, nunca el audio.
 */
@Singleton
class AcoustIdTagLookup @Inject constructor(
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val settings: CurrentSettings,
) : TagLookup {

    override suspend fun available(): Boolean = key().isNotBlank()

    /** La clave escrita en Ajustes; si no hay, la de la app (es una clave de aplicación: va en el APK por diseño). */
    private suspend fun key(): String = settings.get().acoustIdKey.ifBlank { config.acoustIdBuiltInKey }

    override suspend fun lookup(fingerprint: AcousticFingerprint): List<TagSuggestion> {
        val key = key()
        if (key.isBlank()) return emptyList()
        val body = FormBody.Builder()
            .add("client", key)
            .add("meta", "recordings releasegroups")
            .add("duration", fingerprint.durationS.toString())
            .add("fingerprint", fingerprint.fingerprint)
            .add("format", "json")
            .build()
        val request = Request.Builder().url(config.acoustIdApiUrl).post(body).build()
        // Los errores también llegan en JSON (con código 400): de ahí sale el motivo, p. ej. la clave inválida.
        val (code, text) = client.newCall(request).read { response -> response.code to response.limitedText() }
        val parsed = runCatching { ApiJson.decodeFromString(AcoustIdResponse.serializer(), text) }.getOrNull()
            ?: throw HttpStatusException(code, "AcoustID respondió $code")
        problemOf(parsed)?.let { throw it }
        return suggestionsOf(parsed)
    }

    /** null si la respuesta es buena; si no, la excepción que explica por qué. */
    private fun problemOf(response: AcoustIdResponse): IOException? = when {
        response.error?.code == INVALID_KEY -> InvalidTagKeyException(response.error.message)
        response.status != "ok" -> IOException("AcoustID: ${response.error?.message ?: response.status}")
        else -> null
    }

    private fun suggestionsOf(response: AcoustIdResponse): List<TagSuggestion> = response.results
        .sortedByDescending { it.score }
        .flatMap { result ->
            result.recordings.filter { it.title.isNotBlank() }.map { recording ->
                TagSuggestion(
                    title = recording.title,
                    artist = recording.artists.joinToString("") { it.name + it.joinphrase },
                    // El álbum de estudio si lo hay; si no, el primer lanzamiento.
                    album = (recording.releasegroups.firstOrNull { it.type == "Album" } ?: recording.releasegroups.firstOrNull())?.title,
                    score = result.score,
                )
            }
        }
        .distinctBy { "${it.title.lowercase()}|${it.artist.lowercase()}" }
        .take(MAX_SUGGESTIONS)

    private companion object {
        const val MAX_SUGGESTIONS = 5

        /** Código de AcoustID para "invalid API key". */
        const val INVALID_KEY = 4
    }
}

@Serializable
internal data class AcoustIdResponse(
    val status: String = "",
    val results: List<AcoustIdResult> = emptyList(),
    val error: AcoustIdError? = null,
)

@Serializable
internal data class AcoustIdError(val code: Int = 0, val message: String = "")

@Serializable
internal data class AcoustIdResult(val score: Float = 0f, val recordings: List<AcoustIdRecording> = emptyList())

@Serializable
internal data class AcoustIdRecording(
    val title: String = "",
    val artists: List<AcoustIdArtist> = emptyList(),
    val releasegroups: List<AcoustIdReleaseGroup> = emptyList(),
)

@Serializable
internal data class AcoustIdArtist(val name: String = "", val joinphrase: String = "")

@Serializable
internal data class AcoustIdReleaseGroup(val title: String = "", val type: String? = null)
