package dev.angel.sonora.health

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionTallyTest {

    private val tally = SessionTally()

    private fun close(onScreenMs: Long = 0, nowMs: Long = 0) = tally.close(onScreenMs, javaMb = 90, nativeMb = 60, nowMs = nowMs)

    @Test
    fun `a session is told in one line`() {
        repeat(3) { tally.song() }
        tally.playing(playing = true, nowMs = 1_000)
        tally.playing(playing = false, nowMs = 121_000)
        repeat(2) { tally.fault(ErrorCode.LYRICS_SEARCH) }
        tally.fault(ErrorCode.PLAY_SONG)
        tally.lostNetwork()
        repeat(98) { tally.frame(tookMs = 8, budgetMs = 8, where = "home") }
        tally.frame(tookMs = 20, budgetMs = 8, where = "home")
        tally.frame(tookMs = 900, budgetMs = 8, where = "library")

        assertEquals(
            "pantalla 5 min · música 2 min (3 canciones) · fallos LET-01 ×2, REP-01 ×1 · memoria 90 + 60 MB · " +
                "cuadros 100, lentos 2.0 %, congelados 1 · el peor 900 ms (library) · sin red 1 veces",
            close(onScreenMs = 300_000),
        )
    }

    @Test
    fun `the next session starts from zero but the music that keeps playing still counts`() {
        tally.playing(playing = true, nowMs = 1_000)
        assertTrue(close(nowMs = 61_000).contains("música 1 min"))
        // Sigue sonando con la pantalla apagada: la siguiente línea trae lo que sonó desde entonces.
        assertTrue(close(nowMs = 241_000).contains("música 3 min"))
        tally.playing(playing = false, nowMs = 241_000)
        assertEquals(
            "pantalla 0 s · música 0 s (0 canciones) · sin fallos · memoria 90 + 60 MB · cuadros 0, lentos 0.0 %, congelados 0",
            close(),
        )
    }
}
