package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.net.await
import javax.inject.Inject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Comprueba que la dirección de audio de un plan responde antes de entregarla al reproductor. YouTube a veces da a los
 * planes B (Invidious / yt-dlp) y C (cliente de iPhone) direcciones que luego rechaza al pedirlas desde el teléfono
 * (403): sin comprobarlo, la canción se quedaba cargando y saltaba. Rechazada aquí, cuenta como fallo del plan y la
 * cadena pasa al siguiente.
 */
fun interface StreamProbe {
    /** Lanza [HttpStatusException] si el servidor no entrega el audio. */
    suspend fun check(candidate: StreamCandidate)

    companion object {
        /**
         * Solo esos dos planes. El A (NewPipe) no: sus direcciones del cliente de visionOS se piden con POST y un GET
         * normal recibe 403 aunque se reproduzcan bien.
         */
        val PROBED = setOf(ProviderId.YTDLP, ProviderId.INNERTUBE)
    }
}

/** Pide solo el primer byte, con los mismos encabezados con que se reproducirá. */
class HttpStreamProbe @Inject constructor(private val client: OkHttpClient) : StreamProbe {
    override suspend fun check(candidate: StreamCandidate) {
        val request = Request.Builder().url(candidate.url).header("Range", "bytes=0-0").apply {
            candidate.headers.forEach { (name, value) -> header(name, value) }
        }.build()
        client.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code, "El audio no respondió (HTTP ${response.code})")
        }
    }
}
