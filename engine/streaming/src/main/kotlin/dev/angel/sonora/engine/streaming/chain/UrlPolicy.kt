package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamingSettings
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Qué URLs de audio se aceptan de cada proveedor (plan, Seguridad: "lista de esquemas y dominios permitidos
 * por proveedor"). Un proveedor comprometido o un servicio mal configurado no puede mandar al reproductor
 * a cualquier sitio: solo HTTPS y solo a los dominios de cada fuente.
 */
object UrlPolicy {
    private val YOUTUBE_MEDIA = listOf("googlevideo.com", "youtube.com")
    private val JAMENDO = listOf("jamendo.com")

    fun allows(provider: ProviderId, url: String, settings: StreamingSettings): Boolean {
        // El Plan D puede devolver un archivo de la biblioteca local.
        if (provider == ProviderId.FALLBACK && url.startsWith("content://")) return true
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps) return false
        val host = parsed.host
        return when (provider) {
            ProviderId.NEWPIPE, ProviderId.YTDLP -> host.isUnder(YOUTUBE_MEDIA)

            // Piped entrega el audio por su propio proxy (mismo dominio que la instancia) o directo de YouTube.
            ProviderId.PIPED -> host.isUnder(YOUTUBE_MEDIA) || host.isUnder(listOfNotNull(baseDomain(settings.pipedUrl)))

            ProviderId.JAMENDO -> host.isUnder(JAMENDO)

            // Audius es una red descentralizada: sus nodos de contenido cambian, así que basta con HTTPS.
            ProviderId.AUDIUS, ProviderId.FALLBACK -> true
        }
    }

    private fun String.isUnder(domains: List<String>): Boolean = domains.any { this == it || endsWith(".$it") }

    /** "https://api.piped.example.com" → "piped.example.com" (dominio sin el primer nivel de la instancia). */
    private fun baseDomain(url: String): String? {
        val host = url.toHttpUrlOrNull()?.host ?: return null
        val labels = host.split('.')
        return if (labels.size > 2) labels.drop(1).joinToString(".") else host
    }
}
