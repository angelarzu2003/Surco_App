package dev.angel.sonora.update

import dev.angel.sonora.engine.streaming.net.await
import dev.angel.sonora.engine.streaming.net.limitedText
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * La lista completa de Releases de sonora-releases, página por página.
 *
 * GitHub ordena por la fecha del commit de la etiqueta, y todas las publicaciones apuntan al mismo commit: el orden
 * entre ellas es cualquiera. Leer solo la primera página dejaba fuera publicaciones al azar (con 56, la IA completa
 * quedó en la segunda página y nadie la veía). Por eso siempre se leen todas.
 */
internal object ReleasePages {
    private const val PER_PAGE = 100
    private const val MAX_PAGES = 5

    /** Todas las páginas (hasta [MAX_PAGES]); null si alguna falla. */
    suspend fun fetch(client: OkHttpClient): List<String>? {
        val pages = mutableListOf<String>()
        for (page in 1..MAX_PAGES) {
            val request = Request.Builder()
                .url("https://api.github.com/repos/${GitHubUpdateNotice.REPOSITORY}/releases?per_page=$PER_PAGE&page=$page")
                .header("Accept", "application/vnd.github+json")
                .build()
            val body = client.newCall(request).await().use { response -> if (response.isSuccessful) response.limitedText() else null }
                ?: return null
            pages += body
            if (JSONArray(body).length() < PER_PAGE) break
        }
        return pages
    }

    /** Las publicaciones de todas las páginas juntas. */
    fun releases(pages: List<String>): List<JSONObject> = pages.flatMap { page ->
        JSONArray(page).let { releases -> (0 until releases.length()).map(releases::getJSONObject) }
    }
}
