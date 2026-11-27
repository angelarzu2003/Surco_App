package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.TrackId
import kotlin.math.pow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * Peso de cada canción según tus señales (tabla "Señales de comportamiento" del plan), con decaimiento
 * w = s · 2^(−Δt / vida media): lo de hace 30 días cuenta la mitad.
 */
internal object Signals {
    const val LIKE = 3f
    const val DISLIKE = -3f
    const val PLAYLIST_ADD = 2f
    const val DOWNLOAD = 2f
    const val REPEAT = 1.5f
    const val COMPLETE = 1f
    const val PARTIAL = 0.3f
    const val SKIP_LATE = -0.5f
    const val SKIP_EARLY = -1.5f

    private const val COMPLETE_FRACTION = 0.9f
    private const val PARTIAL_FRACTION = 0.5f
    private val EARLY_SKIP = 30.seconds

    /** Volver a poner la misma canción dentro de este rato cuenta como "repetir". */
    private val REPEAT_WINDOW = 1.hours

    fun eventWeight(event: PlayEvent): Float = when {
        event.endReason == PlayEndReason.COMPLETED || event.fraction >= COMPLETE_FRACTION -> COMPLETE
        event.endReason == PlayEndReason.SKIPPED && event.listenedMs < EARLY_SKIP.inWholeMilliseconds -> SKIP_EARLY
        event.endReason == PlayEndReason.SKIPPED && event.fraction < PARTIAL_FRACTION -> SKIP_LATE
        event.fraction >= PARTIAL_FRACTION -> PARTIAL
        else -> 0f
    }

    /** Canciones saltadas en los primeros segundos [SKIPPED_TIMES] veces o más, y nunca escuchadas completas. */
    fun skippedOften(events: List<PlayEvent>): Set<TrackId> = events.groupBy { it.trackId }
        .filterValues { list -> list.count { eventWeight(it) == SKIP_EARLY } >= SKIPPED_TIMES && list.none { eventWeight(it) == COMPLETE } }
        .keys

    private const val SKIPPED_TIMES = 2

    fun decay(ageMs: Long, halfLife: Duration): Float = 2.0.pow(-ageMs.coerceAtLeast(0).toDouble() / halfLife.inWholeMilliseconds).toFloat()

    fun weights(
        events: List<PlayEvent>,
        feedback: Map<TrackId, Pair<Feedback, Long>>,
        playlistAdds: Map<TrackId, Long>,
        downloads: Map<TrackId, Long>,
        nowMs: Long,
        halfLife: Duration,
    ): Map<TrackId, Float> {
        val weights = HashMap<TrackId, Float>()
        fun add(id: TrackId, value: Float, atMs: Long) {
            weights[id] = (weights[id] ?: 0f) + value * decay(nowMs - atMs, halfLife)
        }
        val sorted = events.sortedBy { it.startedAtMs }
        sorted.forEachIndexed { i, event ->
            val previous = sorted.getOrNull(i - 1)
            val weight = eventWeight(event)
            // Escucharla entera dice poco si nadie la eligió: el autoplay o un mix la puso al acabar la anterior. Saltarla
            // sí cuenta completo (no te gustó lo que te pusieron).
            add(event.trackId, if (weight > 0f && autoplayed(event, previous)) weight * AUTOPLAY_SHARE else weight, event.startedAtMs)
            val repeated = previous != null && previous.trackId == event.trackId &&
                event.startedAtMs - previous.startedAtMs < REPEAT_WINDOW.inWholeMilliseconds
            if (repeated) add(event.trackId, REPEAT, event.startedAtMs)
        }
        feedback.forEach { (id, value) -> add(id, if (value.first == Feedback.LIKE) LIKE else DISLIKE, value.second) }
        playlistAdds.forEach { (id, at) -> add(id, PLAYLIST_ADD, at) }
        downloads.forEach { (id, at) -> add(id, DOWNLOAD, at) }
        return weights
    }

    /** Últimas canciones de la sesión actual (sin pausas mayores a [gap]), de la más vieja a la más nueva. */
    fun session(events: List<PlayEvent>, nowMs: Long, gap: Duration, size: Int): List<PlayEvent> {
        val sorted = events.sortedBy { it.startedAtMs }
        if (sorted.isEmpty() || nowMs - sorted.last().endMs() > gap.inWholeMilliseconds) return emptyList()
        var start = sorted.lastIndex
        while (start > 0 && sorted[start].startedAtMs - sorted[start - 1].endMs() <= gap.inWholeMilliseconds) start--
        return sorted.subList(start, sorted.size)
            .filter { it.fraction >= PARTIAL_FRACTION || it.endReason == PlayEndReason.COMPLETED }
            .takeLast(size)
    }

    private fun PlayEvent.endMs() = startedAtMs + listenedMs

    /**
     * La puso la app sola: vino de una recomendación (mix, radio, autoplay) y empezó en cuanto terminó la anterior, sin que
     * se tocara nada. Una recomendación que tocaste tú (en Inicio o en la búsqueda) corta la anterior o empieza tras una
     * pausa, así que cuenta completa.
     */
    fun autoplayed(event: PlayEvent, previous: PlayEvent?): Boolean = event.origin == PlayOrigin.RECOMMENDATION &&
        previous != null && previous.endReason == PlayEndReason.COMPLETED &&
        event.startedAtMs - previous.endMs() in 0..AUTOPLAY_GAP.inWholeMilliseconds

    /** Cuánto vale escuchar entera una canción que puso el autoplay, frente a una que elegiste. */
    const val AUTOPLAY_SHARE = 0.3f
    private val AUTOPLAY_GAP = 15.seconds
}
