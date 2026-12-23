package dev.angel.sonora.engine.streaming.net

import dagger.Lazy
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Comprueba con una petición mínima si de verdad hay internet. Hace falta cuando Android no da por buena la red: su
 * prueba falla con algunas VPN, DNS privados, bloqueadores y routers aunque todo lo demás funcione (22/12).
 */
class InternetProbe(private val client: () -> OkHttpClient, private val urls: List<String>) {

    /** El cliente es perezoso: esto se crea al abrir la app y casi nunca se usa. */
    @Inject
    constructor(client: Lazy<OkHttpClient>) : this(client::get, URLS)

    suspend fun reachable(): Boolean = urls.any { answers(it) }

    /** Solo vale el 204: la página de acceso de un Wi-Fi público contesta otra cosa. */
    private suspend fun answers(url: String): Boolean = try {
        val request = Request.Builder().url(url).header("Cache-Control", "no-cache, no-store").build()
        withTimeoutOrNull(TIMEOUT_MS) { client().newCall(request).await().use { it.code == NO_CONTENT } } == true
    } catch (
        @Suppress("SwallowedException") e: IOException,
    ) {
        false
    }

    private companion object {
        val URLS = listOf("https://music.youtube.com/generate_204", "https://www.gstatic.com/generate_204")
        const val NO_CONTENT = 204
        const val TIMEOUT_MS = 6_000L
    }
}
