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

/**
 * Pide un byte de más adelante (a [PROBE_OFFSET]), con los mismos encabezados con que se reproducirá. Antes se pedía el
 * primero, y en algunos teléfonos YouTube lo daba y rechazaba (403) lo que seguía, ya sonando (registro del 19/12: la
 * dirección pasaba la prueba y la canción se cortaba a los segundos). Una canción más corta que eso contesta 416: vale.
 */
class HttpStreamProbe @Inject constructor(private val client: OkHttpClient) : StreamProbe {
    override suspend fun check(candidate: StreamCandidate) {
        val request = Request.Builder().url(candidate.url).header("Range", "bytes=$PROBE_OFFSET-$PROBE_OFFSET").apply {
            candidate.headers.forEach { (name, value) -> header(name, value) }
        }.build()
        client.newCall(request).await().use { response ->
            if (!response.isSuccessful && response.code != HTTP_RANGE_NOT_SATISFIABLE) {
                throw HttpStatusException(response.code, "El audio no respondió (HTTP ${response.code})")
            }
        }
    }

    private companion object {
        /** 1 MiB: pasado el primer pedazo que el reproductor pide de golpe. */
        const val PROBE_OFFSET = 1_048_576L
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
    }
}
