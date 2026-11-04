package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.streaming.YouTubeStreamHeaders
import javax.inject.Inject
import javax.inject.Singleton
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper

/**
 * YouTube solo entrega el audio o video si se pide como lo pediría el cliente que firmó la URL (el parámetro `c=`):
 * con el agente de la app de Android, iPhone o Vision Pro, o, para el reproductor web, con agente de navegador y
 * Origin/Referer de youtube.com. Pedirla con otro agente (antes iba "Sonora/0.1") responde 403: la canción o el video
 * se queda cargando y termina saltando. Igual que la app de NewPipe; los agentes salen de NewPipe Extractor, así se
 * actualizan con él.
 */
internal fun youTubeStreamHeaders(url: String): Map<String, String> = when {
    !isYouTubeMedia(url) -> emptyMap()

    YoutubeParsingHelper.isAndroidStreamingUrl(url) -> mapOf(USER_AGENT to YoutubeParsingHelper.getAndroidUserAgent(null))

    YoutubeParsingHelper.isIosStreamingUrl(url) -> mapOf(USER_AGENT to YoutubeParsingHelper.getIosUserAgent(null))

    YoutubeParsingHelper.isVisionOsStreamingUrl(url) -> mapOf(USER_AGENT to YoutubeParsingHelper.getVisionOsUserAgent(null))

    else -> mapOf(
        USER_AGENT to OkHttpNewPipeDownloader.USER_AGENT,
        "Origin" to YOUTUBE_ORIGIN,
        "Referer" to YOUTUBE_ORIGIN,
        "Sec-Fetch-Dest" to "empty",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Site" to "cross-site",
    )
}

/** Audio, video, manifiestos HLS y sus trozos: todo lo de googlevideo.com. */
private fun isYouTubeMedia(url: String): Boolean {
    val host = url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()
    return host == GOOGLEVIDEO || host.endsWith(".$GOOGLEVIDEO")
}

/** Para el reproductor y las descargas de videos (fuera de este módulo). */
@Singleton
class NewPipeStreamHeaders @Inject constructor() : YouTubeStreamHeaders {
    override fun forUrl(url: String): Map<String, String> = youTubeStreamHeaders(url)
}

private const val USER_AGENT = "User-Agent"
private const val YOUTUBE_ORIGIN = "https://www.youtube.com"
private const val GOOGLEVIDEO = "googlevideo.com"
