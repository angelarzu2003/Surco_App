package dev.angel.sonora.engine.playback

import androidx.media3.common.Player
import androidx.media3.common.Timeline

/**
 * Si la lista de canciones cambió desde la última vez que se preguntó. `EVENT_TIMELINE_CHANGED` también salta cuando el
 * reproductor solo actualiza datos de la fuente (por ejemplo al conocer la duración), y entonces se recorría toda la cola
 * creando objetos nuevos: con la biblioteca entera en aleatorio, miles. Solo cuenta `PLAYLIST_CHANGED` (agregar, quitar,
 * mover, reemplazar); la duración de cada canción de la cola sale de los metadatos que pone la app, no de la fuente.
 */
internal class QueueChanges : Player.Listener {
    private var changed = false

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) changed = true
    }

    /** true si hubo un cambio de la lista desde la llamada anterior; lo da por atendido. */
    fun consume(): Boolean = changed.also { changed = false }
}
