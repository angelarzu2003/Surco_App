package dev.angel.sonora.core.domain.streaming

import dev.angel.sonora.core.domain.model.TrackSource

/**
 * Deja listas canciones en línea antes de tocarlas: su dirección y, con Wi-Fi, el primer tramo del audio en la caché del
 * reproductor, para que al tocarlas empiecen a sonar sin esperar a la red. Solo es una ayuda: si algo falla no pasa
 * nada y al tocarlas se resuelven como siempre. No lanza excepciones (salvo la cancelación).
 */
interface AudioPreloader {
    suspend fun preload(items: List<Pair<TrackSource, String>>)
}
