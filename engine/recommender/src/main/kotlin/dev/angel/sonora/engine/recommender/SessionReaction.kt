package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.engine.recommender.ia.IaKeys

/**
 * Reaccionar a lo que pasa en esta sesión (mejora C, 10/12). `Signals`, la afinidad por artista y el bandido ya
 * aprenden de días; esto es lo de la última hora:
 * - dos canciones de un mismo artista principal saltadas en los primeros 30 s, sin terminar ninguna suya en la sesión:
 *   ese artista baja fuerte en las tandas siguientes (no se bloquea: si lo pones a mano, suena);
 * - dos canciones seguidas suyas terminadas: sube un poco.
 * Una hora sin reproducir es sesión nueva. No se guarda nada: se calcula del historial cada vez.
 */
internal class SessionReaction(private val down: Set<String>, private val up: Set<String>) {

    /** Lo que se suma al puntaje de una canción de [artist]: negativo fuerte, positivo leve o 0. */
    fun adjust(artist: String): Float = when (IaKeys.mainArtist(artist)) {
        in down -> -DOWN
        in up -> UP
        else -> 0f
    }

    val isEmpty: Boolean get() = down.isEmpty() && up.isEmpty()

    companion object {
        val NONE = SessionReaction(emptySet(), emptySet())

        /** Bajar a un artista que saltas pesa como un "No me gusta" de la sesión (los puntajes van de 0 a ~1). */
        const val DOWN = 1f
        const val UP = 0.1f
        const val GAP_MS = 60 * 60_000L
        const val EARLY_SKIP_MS = 30_000L
        private const val COMPLETE_FRACTION = 0.9f
        private const val SKIPS_TO_DOWN = 2

        /** [history] de la más vieja a la más nueva. */
        fun of(history: List<PlayEvent>, tracks: Map<TrackId, Track>, nowMs: Long): SessionReaction {
            val session = current(history, nowMs)
            if (session.isEmpty()) return NONE
            fun artist(event: PlayEvent) = tracks[event.trackId]?.artist?.takeIf { it.isNotBlank() }?.let(IaKeys::mainArtist)
            val finished = session.filter(::completed).mapNotNullTo(HashSet(), ::artist)
            val down = session.filter { it.startedAtMs >= nowMs - GAP_MS && earlySkip(it) }
                .mapNotNull(::artist)
                .groupingBy { it }.eachCount()
                .filter { (artist, skips) -> skips >= SKIPS_TO_DOWN && artist !in finished }
                .keys
            val up = session.zipWithNext()
                .filter { (a, b) -> completed(a) && completed(b) && artist(a) != null && artist(a) == artist(b) }
                .mapNotNullTo(HashSet()) { artist(it.first) }
            return SessionReaction(down, up - down)
        }

        /** Las escuchas de la sesión en curso: desde el último hueco de una hora; vacía si la última fue hace más. */
        private fun current(history: List<PlayEvent>, nowMs: Long): List<PlayEvent> {
            val last = history.lastOrNull() ?: return emptyList()
            if (nowMs - (last.startedAtMs + last.listenedMs) >= GAP_MS) return emptyList()
            var start = history.size - 1
            while (start > 0 && gap(history[start - 1], history[start]) < GAP_MS) start--
            return history.subList(start, history.size)
        }

        /** Desde que terminó [before] hasta que empezó [after]. */
        private fun gap(before: PlayEvent, after: PlayEvent) = after.startedAtMs - (before.startedAtMs + before.listenedMs)

        private fun earlySkip(event: PlayEvent) = event.endReason == PlayEndReason.SKIPPED && event.listenedMs < EARLY_SKIP_MS

        private fun completed(event: PlayEvent) = event.endReason == PlayEndReason.COMPLETED || event.fraction >= COMPLETE_FRACTION
    }
}
