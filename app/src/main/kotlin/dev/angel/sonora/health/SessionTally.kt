package dev.angel.sonora.health

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import java.util.Locale

/**
 * Lo que se cuenta mientras se usa la app, para resumirlo en una línea al salir. Solo cantidades: ni canciones ni
 * búsquedas. Se llama desde varios hilos.
 */
class SessionTally {
    private val faults = LinkedHashMap<String, Int>()
    private var songs = 0
    private var playedMs = 0L
    private var playingSince = 0L
    private var offline = 0
    private var frames = 0
    private var slowFrames = 0
    private var stalls = 0
    private var worstMs = 0L
    private var worstWhere = ""

    @Synchronized
    fun song() {
        songs++
    }

    @Synchronized
    fun playing(playing: Boolean, nowMs: Long) {
        if (playingSince > 0) playedMs += nowMs - playingSince
        playingSince = if (playing) nowMs else 0
    }

    @Synchronized
    fun lostNetwork() {
        offline++
    }

    @Synchronized
    fun fault(what: ErrorCode) {
        faults.merge(what.code, 1, Int::plus)
    }

    /** Un cuadro dibujado en [tookMs]; con [budgetMs] por cuadro, lento es el que se come otro más. */
    @Synchronized
    fun frame(tookMs: Long, budgetMs: Long, where: String) {
        frames++
        if (tookMs > budgetMs * 2) slowFrames++
        if (tookMs >= STALL_MS) stalls++
        if (tookMs > worstMs) {
            worstMs = tookMs
            worstWhere = where
        }
    }

    /** La línea de esta sesión; después se empieza a contar de cero (lo que siga sonando sigue contando). */
    @Synchronized
    fun close(onScreenMs: Long, javaMb: Long, nativeMb: Long, nowMs: Long): String {
        if (playingSince > 0) playing(playing = true, nowMs)
        val failed = if (faults.isEmpty()) {
            "sin fallos"
        } else {
            "fallos " + faults.entries.sortedByDescending { it.value }.joinToString { "${it.key} ×${it.value}" }
        }
        val slow = if (frames == 0) 0.0 else slowFrames * PERCENT / frames
        val line = listOfNotNull(
            "pantalla ${minutes(onScreenMs)}",
            "música ${minutes(playedMs)} ($songs canciones)",
            failed,
            "memoria $javaMb + $nativeMb MB",
            "cuadros $frames, lentos ${String.format(Locale.ROOT, "%.1f", slow)} %, congelados $stalls",
            "el peor $worstMs ms ($worstWhere)".takeIf { worstMs > 0 },
            "sin red $offline veces".takeIf { offline > 0 },
        ).joinToString(" · ")
        reset()
        return line
    }

    private fun reset() {
        faults.clear()
        songs = 0
        playedMs = 0
        offline = 0
        frames = 0
        slowFrames = 0
        stalls = 0
        worstMs = 0
        worstWhere = ""
    }

    private fun minutes(ms: Long): String = if (ms < MS_PER_MIN) "${ms / MS_PER_S} s" else "${ms / MS_PER_MIN} min"

    companion object {
        /** Desde aquí Android lo llama "congelado" y se nota como un tirón. */
        const val STALL_MS = 700L
        private const val PERCENT = 100.0
        private const val MS_PER_S = 1_000L
        private const val MS_PER_MIN = 60_000L
    }
}
