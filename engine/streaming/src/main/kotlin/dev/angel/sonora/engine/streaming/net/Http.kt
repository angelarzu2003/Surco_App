package dev.angel.sonora.engine.streaming.net

import dev.angel.sonora.core.domain.diagnostics.ErrorReason
import dev.angel.sonora.core.domain.diagnostics.ExplainedError
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Un JSON tolerante: las APIs agregan campos seguido y no deben romper la app. */
val ApiJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
}

/** Respuesta HTTP que no es 2xx. [code] permite distinguir 403/404/429 en el puntaje y el Diagnóstico. */
class HttpStatusException(val code: Int, message: String) :
    IOException(message),
    ExplainedError {
    override val reason: ErrorReason get() = ErrorReason.ofHttp(code)
}

/** GET que se cancela junto con la corrutina (la cadena corta cada intento a los 3 s). */
suspend fun OkHttpClient.get(url: HttpUrl, headers: Map<String, String> = emptyMap()): String {
    val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
    return newCall(request).read {
        if (!it.isSuccessful) throw HttpStatusException(it.code, "HTTP ${it.code} en ${url.host}")
        it.limitedText()
    }
}

/**
 * El texto de la respuesta, si cabe en [maxBytes]. Varias vienen de servidores de voluntarios: una sin fin llenaba la
 * memoria y cerraba la app.
 */
fun Response.limitedText(maxBytes: Long = MAX_TEXT_BYTES): String {
    if (body.source().request(maxBytes + 1)) throw IOException("Respuesta de más de $maxBytes bytes en ${request.url.host}")
    return body.string()
}

/** Las más grandes que usa la app (una lista entera de YouTube Music) no llegan a la mitad. */
private const val MAX_TEXT_BYTES = 16L * 1024 * 1024

suspend fun <T> OkHttpClient.getJson(url: HttpUrl, strategy: DeserializationStrategy<T>, headers: Map<String, String> = emptyMap()): T =
    ApiJson.decodeFromString(strategy, get(url, headers))

/**
 * Pide, lee con [block] y cierra la respuesta en un hilo de red. Con [await] a secas se lee en el hilo de quien llama: desde
 * una pantalla (el principal) Android lanza NetworkOnMainThreadException, y cerrar sin leer también cuenta. Así "YouTube
 * directo" fallaba siempre dentro de la app aunque YouTube le contestara bien (22/12/2026).
 */
suspend fun <T> Call.read(block: (Response) -> T): T = withContext(Dispatchers.IO) { await().use(block) }

suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response) { _, value, _ -> value.close() }
            }

            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }
        },
    )
}

/** Caducidad que YouTube pone en sus URLs (`expire=<epoch s>`), en epoch ms. */
fun youtubeExpiryMs(url: String): Long? = Regex("[?&]expire=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()?.times(MS_PER_SECOND)

const val MS_PER_SECOND = 1000L
