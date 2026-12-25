package dev.angel.sonora.engine.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.SleepTimer
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class, ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SleepTimerControllerTest {

    private val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Context>()).build()
    private var clock = 0L
    private val shown = mutableListOf<SleepTimer?>()

    @After
    fun release() = player.release()

    private fun TestScope.timer() =
        SleepTimerController(player, { player }, { false }, backgroundScope, { clock }, shown::add).also { it.start() }

    /** Suena (o el teléfono está despierto): pasan la hora y la espera. */
    private fun TestScope.awake(time: Duration) {
        // Lo recién pedido empieza antes de que pase el tiempo.
        runCurrent()
        clock += time.inWholeMilliseconds
        advanceTimeBy(time)
        runCurrent()
    }

    /** En pausa y dormido: pasa la hora, pero la espera se queda detenida. */
    private fun TestScope.asleep(time: Duration) {
        runCurrent()
        clock += time.inWholeMilliseconds
    }

    @Test
    fun `it stops the music at its time`() = runTest {
        val timer = timer()
        player.playWhenReady = true
        timer.set(SleepTimer.At(30.minutes.inWholeMilliseconds))
        awake(29.minutes)
        assertTrue(player.playWhenReady)
        awake(2.minutes)
        assertFalse(player.playWhenReady)
        assertNull(timer.current)
        assertEquals("el volumen vuelve", 1f, player.volume)
    }

    @Test
    fun `one that ended while the phone slept does not stop the music the next day`() = runTest {
        val timer = timer()
        timer.set(SleepTimer.At(30.minutes.inWholeMilliseconds))
        awake(5.minutes)
        asleep(9.hours)

        player.playWhenReady = true

        assertNull(timer.current)
        assertNull("y se quita de la pantalla", shown.last())
        awake(1.hours)
        assertTrue(player.playWhenReady)
    }

    @Test
    fun `after sleeping a while it still stops at the time you chose`() = runTest {
        val timer = timer()
        timer.set(SleepTimer.At(60.minutes.inWholeMilliseconds))
        asleep(40.minutes)

        player.playWhenReady = true
        awake(18.minutes)
        assertTrue(player.playWhenReady)
        awake(3.minutes)
        assertFalse(player.playWhenReady)
    }
}
