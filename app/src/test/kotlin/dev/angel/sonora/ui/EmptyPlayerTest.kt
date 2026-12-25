package dev.angel.sonora.ui

import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.testing.FakePlaybackController
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EmptyPlayerTest {

    private val playback = FakePlaybackController()

    @Test
    fun `a queue that comes back while the app opens keeps the player open`() = runTest {
        val closing = launch { playback.state.awaitEmpty() }
        advanceTimeBy(3_000)
        playback.setQueue(listOf(testTrack(1)))
        advanceTimeBy(60_000)

        assertTrue("sigue abierto", closing.isActive)
        closing.cancel()
    }

    @Test
    fun `without a saved queue it does not stay empty`() = runTest {
        val closing = launch { playback.state.awaitEmpty() }
        advanceTimeBy(5_000)

        assertTrue(closing.isCompleted)
    }

    @Test
    fun `it closes right after the last song is taken out of the queue`() = runTest {
        playback.setQueue(listOf(testTrack(1)))
        val closing = launch { playback.state.awaitEmpty() }
        advanceTimeBy(1_000)
        assertFalse(closing.isCompleted)

        playback.mutableState.value = PlaybackState()
        advanceTimeBy(1_000)

        assertTrue(closing.isCompleted)
    }

    @Test
    fun `changing one queue for another does not close it`() = runTest {
        playback.setQueue(listOf(testTrack(1)))
        val closing = launch { playback.state.awaitEmpty() }
        advanceTimeBy(1_000)

        playback.mutableState.value = PlaybackState()
        advanceTimeBy(100)
        playback.setQueue(listOf(testTrack(2)))
        advanceTimeBy(60_000)

        assertTrue(closing.isActive)
        closing.cancel()
    }
}
