package dev.angel.sonora.engine.streaming.video

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.SkipCategory
import dev.angel.sonora.core.domain.model.SkipSegment
import dev.angel.sonora.core.domain.repository.SkipSegments
import dev.angel.sonora.engine.streaming.net.ApiJson
import dev.angel.sonora.engine.streaming.net.get
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Tramos para saltar de [SponsorBlock](https://wiki.sponsor.ajay.app/w/API_Docs) (abierto, sin clave). Por
 * privacidad no se manda el id del video: se pide por los 4 primeros caracteres de su SHA-256 (llegan los de muchos
 * videos y aquí se elige el nuestro), así el servidor no sabe qué se está viendo.
 */
@Singleton
class SponsorBlockSegments @Inject constructor(private val client: OkHttpClient) : SkipSegments {

    override suspend fun forVideo(id: String): List<SkipSegment> = try {
        val url = "$API/${hashPrefix(id)}".toHttpUrl().newBuilder()
            .addQueryParameter("categories", CATEGORIES.keys.joinToString(",", "[", "]") { "\"$it\"" })
            .addQueryParameter("actionType", "skip")
            .build()
        parse(client.get(url), id)
    } catch (e: CancellationException) {
        throw e
    } catch (
        // 404 = ningún video con ese prefijo tiene tramos; sin red o caído: se ve el video completo.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.VIDEO_SKIP_PARTS, e)
        emptyList()
    }

    internal companion object {
        private const val API = "https://sponsor.ajay.app/api/skipSegments"
        private const val PREFIX_LENGTH = 4
        private const val MS_PER_SECOND = 1000.0

        /** Lo que se salta solo: lo que casi nadie quiere ver dos veces. Intros y finales se dejan. */
        val CATEGORIES = mapOf(
            "sponsor" to SkipCategory.SPONSOR,
            "selfpromo" to SkipCategory.SELF_PROMO,
            "interaction" to SkipCategory.INTERACTION,
        )

        fun hashPrefix(id: String): String = MessageDigest.getInstance("SHA-256")
            .digest(id.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(PREFIX_LENGTH)

        /** Los tramos de [id] (la respuesta trae los de todos los videos con el mismo prefijo), en orden. */
        fun parse(json: String, id: String): List<SkipSegment> = ApiJson
            .decodeFromString(ListSerializer(SponsorVideo.serializer()), json)
            .firstOrNull { it.videoID == id }
            ?.segments.orEmpty()
            .mapNotNull { segment ->
                val category = CATEGORIES[segment.category] ?: return@mapNotNull null
                val (start, end) = segment.segment.takeIf { it.size == 2 } ?: return@mapNotNull null
                SkipSegment((start * MS_PER_SECOND).toLong(), (end * MS_PER_SECOND).toLong(), category)
                    .takeIf { segment.actionType == "skip" && it.endMs > it.startMs }
            }
            .sortedBy { it.startMs }
    }
}

@Serializable
internal data class SponsorVideo(val videoID: String = "", val segments: List<SponsorSegment> = emptyList())

@Serializable
internal data class SponsorSegment(val category: String = "", val actionType: String = "skip", val segment: List<Double> = emptyList())
