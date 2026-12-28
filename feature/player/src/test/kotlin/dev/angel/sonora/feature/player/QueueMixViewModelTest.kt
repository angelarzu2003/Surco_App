package dev.angel.sonora.feature.player

import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.testing.FakePlayQueue
import dev.angel.sonora.core.testing.FakePlaybackController
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.FakeTrackFeaturesStore
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class QueueMixViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val controller = FakePlaybackController()
    private val queue = FakePlayQueue()
    private val features = FakeTrackFeaturesStore()

    private fun analyzed(id: Long, bpm: Float) = TrackFeatures(
        trackId = TrackId(id), bpm = bpm, beatStrength = 0.5f, key = 0, major = true, keyConfidence = 0.8f, energy = 0.5f,
        loudnessLufs = -10f, brightness = 0.5f, spectralCutoffHz = 20_000f, suspectedLossy = false, suspectedUpsampled = false,
        embedding = FloatArray(4), version = 3, analyzedAtMs = 0,
    )

    private fun order() = QueueMixViewModel(controller, queue, features, FakeSettingsRepository()).orderForMix()

    /** El orden se calcula en otro hilo: aquí el tiempo es el de verdad. */
    private suspend fun answer(): List<List<String>> = withContext(Dispatchers.Default) {
        withTimeout(5.seconds) { while (queue.arranged.isEmpty()) delay(10.milliseconds) }
        queue.arranged
    }

    @Test
    fun `the queue changes once, with what is already playing left alone`() = runTest {
        controller.setQueue((1L..5).map { testTrack(it) }, currentIndex = 1)
        features.put(analyzed(2, bpm = 120f))
        features.put(analyzed(3, bpm = 150f))
        features.put(analyzed(5, bpm = 122f))

        order()

        // La que encaja, la de otro tempo y al final la que no se analizó; k1 ya sonó y k2 es la que suena.
        assertEquals(listOf(listOf("k5", "k3", "k4")), answer())
    }

    @Test
    fun `with nothing in the queue it does nothing`() = runTest {
        order()
        assertEquals(emptyList<List<String>>(), queue.arranged)
    }
}
