package dev.angel.sonora.core.domain.streaming

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.TrackSource

/**
 * Cuánto tardó en sonar una canción en línea. Sin título, artista ni dirección: solo números y de dónde vinieron, para
 * comparar el arranque antes y después de un cambio con medidas reales del teléfono.
 */
data class StartupEntry(
    /** La fuente (`youtube`, `audius`…), no la canción. */
    val source: String,
    /** El plan que dio la dirección (`newpipe`, `ytdlp`…); con [fromCache] es el que la dio la primera vez. */
    val plan: String,
    /** Lo que tardó la cadena en entregar la dirección (cero casi siempre si venía de la caché). */
    val resolveMs: Long,
    /** La dirección ya estaba lista (precarga o canción reciente) y no hubo que preguntarle a ningún plan. */
    val fromCache: Boolean,
    /** Fue la primera vez que ese plan respondió en este proceso: el arranque en frío de NewPipe. */
    val cold: Boolean,
    /** Desde que se pidió reproducir hasta que empezó a sonar de verdad. */
    val soundMs: Long,
    /** El comienzo del audio ya estaba guardado en el teléfono (precarga o canción ya escuchada): no se esperó a la red. */
    val audioCached: Boolean = false,
)

/** Cómo entregó la cadena la dirección de una canción (lo que luego se junta con lo que tardó en sonar). */
data class StartupResolution(val plan: ProviderId, val ms: Long, val fromCache: Boolean, val cold: Boolean)

/**
 * Las últimas canciones en línea que empezaron a sonar, solo en memoria (nada se escribe a disco y se pierden al cerrar
 * la app). Anotar es instantáneo y no bloquea: la cadena y el reproductor lo llaman desde sus hilos.
 */
interface StartupLog {
    /** La cadena entregó la dirección de una canción. Se junta con [playing] cuando esa misma canción suena. */
    fun resolved(source: TrackSource, sourceId: String, resolution: StartupResolution)

    /** El reproductor abrió la canción desde el principio; [cached]: su comienzo ya estaba en la caché de audio. */
    fun audioCached(source: TrackSource, sourceId: String, cached: Boolean) = Unit

    /** La canción empezó a sonar [soundMs] después de pedirla. Sin [resolved] previo (descargas) no se anota. */
    fun playing(source: TrackSource, sourceId: String, soundMs: Long)

    /** De la más reciente a la más vieja. */
    suspend fun recent(): List<StartupEntry>
}
