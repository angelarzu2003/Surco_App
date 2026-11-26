package dev.angel.sonora.engine.streaming.lyrics

import android.util.LruCache
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.model.TranslationResult
import dev.angel.sonora.core.domain.model.TranslationResult.Reason
import dev.angel.sonora.core.domain.repository.LyricsTranslator
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Traduce la letra con el traductor web de Google (sin clave), al idioma del teléfono. Se manda la letra entera con una
 * línea por renglón y se vuelve a partir por renglones. Se eligió en línea y no ML Kit en el teléfono: traduce mejor y
 * ML Kit sumaba ~35 MB al APK (el dueño, 26/11). La letra sale del teléfono, solo al tocar "Traducir".
 *
 * Recuerda las últimas letras traducidas: volver a abrir la letra o regresar a una canción no vuelve a pedirla.
 */
@Singleton
class OnlineLyricsTranslator @Inject constructor(private val client: OkHttpClient, private val network: NetworkStatus) :
    LyricsTranslator {

    private val cache = LruCache<String, TranslationResult>(CACHE_SIZE)

    override suspend fun translate(lines: List<String>): TranslationResult {
        if (!network.canStream.value) return TranslationResult.Failed(Reason.OFFLINE)
        val target = Locale.getDefault().language.ifBlank { "es" }
        val key = "$target:${lines.hashCode()}"
        cache.get(key)?.let { return it }
        val result = try {
            request(lines, target)
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Sin red a mitad, el traductor caído o una respuesta con otra forma.
            @Suppress("TooGenericExceptionCaught") _: Exception,
        ) {
            TranslationResult.Failed(if (network.canStream.value) Reason.ERROR else Reason.OFFLINE)
        }
        // Un fallo no se recuerda: al volver la red puede salir.
        if (result !is TranslationResult.Failed) cache.put(key, result)
        return result
    }

    private suspend fun request(lines: List<String>, target: String): TranslationResult = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$ENDPOINT?client=gtx&sl=auto&tl=$target&dt=t")
            .post(FormBody.Builder().add("q", lines.joinToString("\n")).build())
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Traductor: HTTP ${response.code}")
            parse(response.body.string(), lines, target)
        }
    }

    internal companion object {
        const val ENDPOINT = "https://translate.googleapis.com/translate_a/single"
        const val CACHE_SIZE = 30

        /**
         * `[[["traducción","original",…],…],null,"en",…]`: se juntan los trozos y se parte por renglón. Si el traductor
         * juntó o partió renglones, no se muestra nada (mejor que traducciones desfasadas de su línea).
         */
        fun parse(json: String, lines: List<String>, target: String): TranslationResult {
            val root = Json.parseToJsonElement(json).jsonArray
            val source = root.getOrNull(2)?.jsonPrimitive?.contentOrNull.orEmpty()
            if (source.substringBefore('-') == target) return TranslationResult.SameLanguage
            val joined = (root.getOrNull(0) as? JsonArray).orEmpty()
                .joinToString("") { part -> (part as? JsonArray)?.getOrNull(0)?.jsonPrimitive?.contentOrNull.orEmpty() }
            val out = joined.split("\n")
            val aligned = out.size == lines.size
            return TranslationResult.Done(
                source,
                lines.indices.map { i -> if (lines[i].isBlank() || !aligned) null else out[i].trim().ifEmpty { null } },
            ).takeIf { done -> done.lines.any { it != null } } ?: TranslationResult.Failed(Reason.ERROR)
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class LyricsTranslationModule {
    @Binds
    abstract fun translator(impl: OnlineLyricsTranslator): LyricsTranslator
}
