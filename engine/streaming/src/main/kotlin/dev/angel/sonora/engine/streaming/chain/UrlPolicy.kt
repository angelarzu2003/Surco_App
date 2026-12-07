package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.engine.streaming.provider.PublicInstances
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Qué URLs de audio se aceptan de cada proveedor (plan, Seguridad: "lista de esquemas y dominios permitidos
 * por proveedor"). Un proveedor comprometido o un servicio mal configurado no puede mandar al reproductor
 * a cualquier sitio: solo HTTPS y solo a los dominios de cada fuente.
 */
object UrlPolicy {
    private val YOUTUBE_MEDIA = listOf("googlevideo.com", "youtube.com")
    private val FLAC_FINDER_DOMAINS = listOf(
        "flacmusicfinder.top",
        "flacmusicfinder.com",
        "hostuje.net",
        "hostuje.info",
        "hostuje.org",
    )

    /**
     * Fuentes con dominios fijos. archive.org redirige cada descarga a uno de sus servidores (ia800….us.archive.org);
     * los archivos de la música de videojuegos están en vgmtreasurechest.com (y sus servidores).
     */
    private val FIXED_DOMAINS = mapOf(
        ProviderId.JAMENDO to listOf("jamendo.com"),
        ProviderId.ARCHIVE to listOf("archive.org"),
        ProviderId.KHINSIDER to listOf("vgmtreasurechest.com", "khinsider.com", "squid.wtf"),
    )

    fun allows(provider: ProviderId, url: String, settings: StreamingSettings, policy: SourcePolicy = SourcePolicy()): Boolean {
        // El Plan D puede devolver un archivo de la biblioteca local.
        if (provider == ProviderId.FALLBACK && url.startsWith("content://")) return true
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps) return false
        val host = parsed.host
        if (!policy.allowsHost(host)) return false
        return when (provider) {
            ProviderId.NEWPIPE, ProviderId.INNERTUBE -> host.isUnder(YOUTUBE_MEDIA)

            ProviderId.YTDLP -> host.isUnder(YOUTUBE_MEDIA) || isPublicProxy(host, settings)

            ProviderId.JAMENDO, ProviderId.ARCHIVE, ProviderId.KHINSIDER -> host.isUnder(FIXED_DOMAINS.getValue(provider))

            // Con catálogo propio, solo se permite su host; sin él, se usa el buscador FLAC integrado.
            ProviderId.OWNED_FLAC -> if (settings.ownedFlacCatalogReady) {
                host == settings.ownedFlacCatalogUrl.toHttpUrlOrNull()?.host
            } else {
                host.isUnder(FLAC_FINDER_DOMAINS)
            }

            // Audius es una red descentralizada: sus nodos de contenido cambian, así que basta con HTTPS.
            ProviderId.AUDIUS, ProviderId.FALLBACK -> true
        }
    }

    /** Sin servicio propio, el Plan B entrega el audio por el proxy de un servidor público de Invidious. */
    private fun isPublicProxy(host: String, settings: StreamingSettings): Boolean =
        settings.ytDlpUrl.isBlank() && settings.publicServersAllowed && PublicInstances.isPublicInstanceHost(host)

    private fun String.isUnder(domains: List<String>): Boolean = domains.any { this == it || endsWith(".$it") }
}
