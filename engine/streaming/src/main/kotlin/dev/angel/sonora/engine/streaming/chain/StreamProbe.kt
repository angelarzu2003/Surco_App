package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.net.await
import javax.inject.Inject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Comprueba que la dirección de audio de un plan responde antes de entregarla al reproductor. YouTube a veces da
 * direcciones que luego rechaza (403): sin comprobarlo, la canción se cortaba a los segundos o saltaba. Rechazada aquí,
 * cuenta como fallo del plan y la cadena pasa al siguiente antes de que suene nada.
 */
fun interface StreamProbe {
    /** Lanza [HttpStatusException] si el servidor no entrega el audio. */
    suspend fun check(candidate: StreamCandidate)

    companion object {
        /** Los de YouTube; los demás catálogos no rechazan sus propias direcciones. */
        val PROBED = setOf(ProviderId.INNERTUBE, ProviderId.NEWPIPE, ProviderId.YTDLP)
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
            // Como la pide el reproductor: las del cliente visionOS van con POST y un GET recibe 403 aunque sirvan.
            if (candidate.provider == ProviderId.NEWPIPE) post(YOUTUBE_POST_BODY.toRequestBody())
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
        val YOUTUBE_POST_BODY = byteArrayOf(0x78, 0)
    }
}
