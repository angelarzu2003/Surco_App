package dev.angel.sonora.feature.home

import dev.angel.sonora.core.testing.FakePlaybackController
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ResumeViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `it knows the song was paused even if nobody was looking at Home`() = runTest(main.dispatcher) {
        val playback = FakePlaybackController().apply { setQueue(listOf(testTrack(1))) }
        playback.mutableState.value = playback.mutableState.value.copy(isPlaying = true)
        val viewModel = ResumeViewModel(playback)
        advanceTimeBy(60_000)
        assertEquals(true, viewModel.song.value?.playing)

        playback.mutableState.value = playback.mutableState.value.copy(isPlaying = false)
        advanceTimeBy(1)
        assertEquals(false, viewModel.song.value?.playing)
    }
}
