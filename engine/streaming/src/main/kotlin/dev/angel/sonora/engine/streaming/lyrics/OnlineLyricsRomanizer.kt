package dev.angel.sonora.engine.streaming.lyrics

import android.util.LruCache
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.LyricsScript
import dev.angel.sonora.core.domain.model.TranslationResult
import dev.angel.sonora.core.domain.model.TranslationResult.Reason
import dev.angel.sonora.core.domain.repository.LyricsRomanizer
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.engine.streaming.net.limitedText
import java.io.IOException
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
 * Romaniza con el mismo traductor web de Google que traduce la letra (en el teléfono, el japonés necesita un diccionario
 * de kanjis de decenas de MB). Google junta los renglones, así que cada línea va separada con [SEPARATOR], que deja tal
 * cual: si no vuelven tantas como se mandaron, no se muestra nada. Solo se piden las líneas que no están en letras latinas.
 */
@Singleton
class OnlineLyricsRomanizer @Inject constructor(private val client: OkHttpClient, private val network: NetworkStatus) :
    LyricsRomanizer {

    private val cache = LruCache<String, TranslationResult>(CACHE_SIZE)

    override suspend fun romanize(lines: List<String>): TranslationResult {
        val wanted = lines.filter(LyricsScript::needsRomanization).map(::clean).distinct()
        if (wanted.isEmpty()) return TranslationResult.SameLanguage
        val key = lines.joinToString("\n")
        cache.get(key)?.let { return it }
        if (!network.canStream.value) return TranslationResult.Failed(Reason.OFFLINE)
        val language = LyricsScript.languageOf(wanted)
        return try {
            val latin = withContext(Dispatchers.IO) { wanted.chunked(LINES_PER_REQUEST).flatMap { request(it, language) } }
            val byLine = wanted.zip(latin).toMap()
            TranslationResult.Done(language, lines.map { byLine[clean(it)]?.ifBlank { null } }).also { cache.put(key, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Sin red a mitad, el servicio caído o una respuesta con otra forma.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.LYRICS_ROMANIZE, e)
            TranslationResult.Failed(if (network.canStream.value) Reason.ERROR else Reason.OFFLINE)
        }
    }

    private fun request(lines: List<String>, language: String): List<String> {
        var failure = IOException("Romanizar: sin respuesta")
        for (endpoint in ENDPOINTS) {
            val form = FormBody.Builder().add("q", lines.joinToString(SEPARATOR)).build()
            val request = Request.Builder().url("$endpoint&sl=$language&tl=en&dt=rm").post(form).build()
            try {
                return client.newCall(request).execute().use { response ->
                    val body = response.limitedText()
                    if (!response.isSuccessful || body.trimStart().startsWith("<")) throw IOException("Romanizar: HTTP ${response.code}")
                    parse(body, lines.size)
                }
            } catch (e: IOException) {
                failure = e
            }
        }
        throw failure
    }

    private fun clean(line: String): String = line.replace(MARK, ' ').trim()

    internal companion object {
        const val MARK = '◆'
        const val SEPARATOR = " ◆ "
        const val CACHE_SIZE = 30
        const val LINES_PER_REQUEST = 30
        private const val ROMANIZED = 3

        val ENDPOINTS = listOf(
            "https://clients5.google.com/translate_a/single?client=dict-chrome-ex",
            "https://translate.googleapis.com/translate_a/single?client=gtx",
        )

        /** `[[[null,null,null,"Yoru ni ◆ kimi wa"]],null,"ja",…]`: una lectura por línea o nada. */
        fun parse(json: String, expected: Int): List<String> {
            val parts = (Json.parseToJsonElement(json).jsonArray.getOrNull(0) as? JsonArray).orEmpty()
            val text = parts.joinToString("") { (it as? JsonArray)?.getOrNull(ROMANIZED)?.jsonPrimitive?.contentOrNull.orEmpty() }
            val lines = text.split(MARK).map { it.trim() }
            if (text.isBlank() || lines.size != expected) throw IOException("Romanizar: ${lines.size} de $expected líneas")
            return lines
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class LyricsRomanizationModule {
    @Binds
    abstract fun romanizer(impl: OnlineLyricsRomanizer): LyricsRomanizer
}
