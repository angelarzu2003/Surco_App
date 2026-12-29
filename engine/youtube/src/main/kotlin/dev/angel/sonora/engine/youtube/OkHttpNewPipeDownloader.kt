package dev.angel.sonora.engine.youtube

import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request.Builder
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

/** Puente entre NewPipe Extractor y el cliente HTTP de la app (sin cookies ni sesión de Google). [rest] y [pace]: solo para buscar. */
internal class OkHttpNewPipeDownloader(
    private val client: OkHttpClient,
    private val rest: SearchRest,
    private val pace: SearchPace = SearchPace(),
) : Downloader() {

    override fun execute(request: Request): Response {
        val searching = MUSIC_SEARCH in request.url()
        if (searching && rest.isResting) throw IOException("YouTube Music rechazó las búsquedas hace poco: se le deja descansar")
        if (searching) pace.onSearch()
        val body = request.dataToSend()?.toRequestBody()
        val builder = Builder()
            .url(request.url())
            .method(request.httpMethod(), body)
            .header("User-Agent", USER_AGENT)
        request.headers().forEach { (name, values) ->
            builder.removeHeader(name)
            values.forEach { builder.addHeader(name, it) }
        }
        client.newCall(builder.build()).execute().use { response ->
            if (searching) rest.onAnswer(response.code)
            if (response.code == TOO_MANY_REQUESTS) {
                throw ReCaptchaException("YouTube pide verificación (429)", request.url())
            }
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                response.body.string(),
                response.request.url.toString(),
            )
        }
    }

    companion object {
        private const val TOO_MANY_REQUESTS = 429

        /** La búsqueda de YouTube Music (canciones, videos, álbumes y artistas); reproducir va por otra dirección. */
        private const val MUSIC_SEARCH = "//music.youtube.com/youtubei/v1/search"

        /** El mismo agente de escritorio que usa NewPipe; YouTube responde distinto a agentes desconocidos. */
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
    }
}
