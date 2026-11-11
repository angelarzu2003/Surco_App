package dev.angel.sonora.engine.playback.streaming

import dev.angel.sonora.core.domain.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StartupTimerTest {

    private var now = 10_000L
    private val timer = StartupTimer { now }
    private val a = TrackSource.YOUTUBE to "a"
    private val b = TrackSource.YOUTUBE to "b"

    @Test
    fun `measures from the request to the first time it plays`() {
        timer.requested(a)
        now += 1_850
        assertEquals(1_850L, timer.playing(a))
    }

    @Test
    fun `only the first play counts`() {
        timer.requested(a)
        now += 300
        timer.playing(a)
        now += 5_000
        assertNull(timer.playing(a))
    }

    @Test
    fun `asking for another song drops the previous one`() {
        timer.requested(a)
        now += 100
        timer.requested(b)
        now += 400
        assertNull(timer.playing(a))
        // El tiempo de la nueva cuenta desde que se pidió ella, no desde la anterior.
        assertEquals(400L, timer.playing(b))
    }

    @Test
    fun `a cancelled request is not measured`() {
        timer.requested(a)
        timer.cancel()
        now += 200
        assertNull(timer.playing(a))
    }

    @Test
    fun `a song that was not requested is not measured`() {
        assertNull(timer.playing(a))
    }
}
