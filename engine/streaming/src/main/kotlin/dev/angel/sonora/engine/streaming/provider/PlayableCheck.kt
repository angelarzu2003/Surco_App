package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.engine.streaming.net.await
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Pide el audio como lo pedirá el reproductor (rango abierto, mismas cabeceras) y solo mira la respuesta: no se lee el
 * archivo. YouTube puede entregar direcciones que luego rechaza con 403. Pasó con las del cliente de iPhone sin poToken
 * (nov. 2026): el plan C contestaba más rápido que NewPipe, ganaba la carrera de la cadena y ninguna canción sonaba.
 * Con esto un plan así cuenta como fallo y gana el siguiente; si YouTube vuelve a aceptarlas, se usan solas otra vez.
 */
internal suspend fun OkHttpClient.ensurePlayable(candidate: StreamCandidate) {
    val request = Request.Builder()
        .url(candidate.url)
        .header("Range", "bytes=0-")
        .apply { candidate.headers.forEach { (name, value) -> header(name, value) } }
        .build()
    val code = newCall(request).await().use { it.code }
    if (code !in PLAYABLE_CODES) throw IOException("La plataforma rechaza el audio de ${candidate.provider.key} (HTTP $code)")
}

private val PLAYABLE_CODES = 200..299
