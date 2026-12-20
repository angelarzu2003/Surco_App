package dev.angel.sonora.engine.playback.cast

/**
 * Sabe si la canción que suena en el aparato ya terminó, con lo que este dice en cada consulta (cada segundo).
 *
 * Antes solo se creía a la posición que reporta el aparato. La Xbox (reporte del dueño, 16/12: "a veces solo deja 1
 * canción y se reinicia sola") no siempre la da bien: si al terminar decía 0:00, Surco pensaba que la habían detenido a
 * mitad y no pasaba a la siguiente; y si la volvía a empezar sola, se quedaba repitiéndola. Ahora además se cuenta el
 * tiempo que lleva sonando, y se da por terminada si el aparato:
 * - se detiene o se pausa cerca del final;
 * - la vuelve a empezar sola justo después del final;
 * - se queda "sonando" con la posición congelada en el final, o (si nunca dice la posición) sigue "sonando" más allá
 *   de lo que dura.
 */
internal class TrackEnd(private val now: () -> Long) {
    private var playedMs = 0L
    private var lastPlayingAt = 0L
    private var reportsPosition = false
    private var lastReported = -1L
    private var frozenPolls = 0

    /** Hasta dónde llegó: lo que dice el aparato o, si nunca dice la posición, el tiempo que lleva sonando. */
    var progressMs = 0L
        private set

    /** El aparato pasó del final sin detenerse (la volvió a empezar o se quedó ahí): hay que pasar a la siguiente. */
    var overran = false
        private set

    /** Canción nueva en el aparato, desde [fromMs]. */
    fun reset(fromMs: Long) {
        playedMs = fromMs
        lastPlayingAt = 0
        reportsPosition = false
        lastReported = -1
        frozenPolls = 0
        progressMs = fromMs
        overran = false
    }

    /** Se adelantó o se regresó desde el teléfono. */
    fun seeked(toMs: Long) {
        playedMs = toMs
        progressMs = toMs
        lastReported = -1
        frozenPolls = 0
        lastPlayingAt = 0
        overran = false
    }

    /** Una consulta al aparato: su estado (PLAYING, PAUSED_PLAYBACK, STOPPED…), su posición y la duración conocida. */
    fun observe(transport: String, positionMs: Long, durationMs: Long) {
        val playing = transport == PLAYING
        countPlaying(playing)
        if (positionMs > 0) reportsPosition = true
        // Detenida o cargando: lo que diga ahora la posición (casi siempre 0) no cuenta; vale hasta dónde llegó antes.
        if (!playing && transport != PAUSED) return
        val current = if (reportsPosition) positionMs else playedMs
        frozenPolls = if (playing && reportsPosition && positionMs == lastReported) frozenPolls + 1 else 0
        lastReported = positionMs
        val restarted = playing && restartedAlone(current, durationMs)
        overran = restarted || (playing && stuckAtEnd(current, durationMs))
        if (!restarted) progressMs = current
    }

    private fun countPlaying(playing: Boolean) {
        val at = now()
        if (playing && lastPlayingAt > 0) playedMs += (at - lastPlayingAt).coerceIn(0, MAX_STEP_MS)
        lastPlayingAt = if (playing) at else 0L
    }

    /** Iba en el final y ahora está al principio, sin haberse detenido. */
    private fun restartedAlone(current: Long, durationMs: Long): Boolean =
        reportsPosition && durationMs > 0 && progressMs >= durationMs - END_MARGIN_MS && current < RESTART_WINDOW_MS

    /** "Sonando" con la posición quieta en el final o, si no dice la posición, más allá de lo que dura. */
    private fun stuckAtEnd(current: Long, durationMs: Long): Boolean = when {
        durationMs <= 0 -> false
        reportsPosition -> frozenPolls >= FROZEN_POLLS && current >= durationMs - END_MARGIN_MS
        else -> current >= durationMs + OVERRUN_MS
    }

    /** ¿Llegó al final? Sin duración conocida, cualquier parada cuenta como final (como antes). */
    fun atEnd(durationMs: Long): Boolean = durationMs <= 0 || progressMs >= durationMs - END_MARGIN_MS

    companion object {
        const val PLAYING = "PLAYING"
        const val PAUSED = "PAUSED_PLAYBACK"

        /** Entre dos consultas la canción avanza ~1 s (más si la red va lenta): margen para "llegó al final". */
        const val END_MARGIN_MS = 8_000L

        /** Más de esto entre dos consultas no se cuenta entero (el teléfono se durmió, la red se cortó). */
        const val MAX_STEP_MS = 3_000L

        /** Si tras el final la posición vuelve a menos de esto, el aparato la empezó de nuevo por su cuenta. */
        const val RESTART_WINDOW_MS = 15_000L

        /** Consultas seguidas "sonando" con la posición quieta en el final. */
        const val FROZEN_POLLS = 4

        /** Sin posición del aparato: tanto más allá de lo que dura y se da por terminada. */
        const val OVERRUN_MS = 6_000L
    }
}
