package dev.angel.sonora.feature.player

import dev.angel.sonora.core.domain.model.Authenticity
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.LrcParser
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.ResolvedStream
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.FakeAudioRouteMonitor
import dev.angel.sonora.core.testing.FakeCastController
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeLyricsRepository
import dev.angel.sonora.core.testing.FakePlaybackController
import dev.angel.sonora.core.testing.FakeStreamResolver
import dev.angel.sonora.core.testing.FakeTrackFeaturesStore
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val tracks = listOf(testTrack(1), testTrack(2))
    private val library = FakeLibraryRepository().apply { this.tracks.value = this@PlayerViewModelTest.tracks }
    private val features = FakeTrackFeaturesStore()
    private val controller = FakePlaybackController().apply { setQueue(tracks, currentIndex = 0) }
    private val viewModel by lazy {
        PlayerViewModel(
            controller,
            library,
            FakeStreamResolver(),
            FakeAudioRouteMonitor(),
            FakeLyricsRepository(),
            features,
            FakeCastController(),
        )
    }

    @Test
    fun `like toggles on and off for the current song`() = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.feedback.collect {} }

        viewModel.toggleLike()
        assertEquals(Feedback.LIKE, library.feedback.value[tracks[0].id])

        viewModel.toggleLike()
        assertNull(library.feedback.value[tracks[0].id])
    }

    @Test
    fun `dislike marks the song and skips to the next one`() = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.feedback.collect {} }

        viewModel.toggleDislike()
        assertEquals(Feedback.DISLIKE, library.feedback.value[tracks[0].id])
        assertTrue("skipNext" in controller.calls)
    }

    @Test
    fun `removing a dislike does not skip`() = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.feedback.collect {} }
        library.setFeedback(tracks[0].id, Feedback.DISLIKE)

        viewModel.toggleDislike()
        assertNull(library.feedback.value[tracks[0].id])
        assertFalse("skipNext" in controller.calls)
    }

    @Test
    fun `current track comes from the library so its quality data is available`() = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.currentTrack.collect {} }
        assertEquals(tracks[0], viewModel.currentTrack.value)
    }

    @Test
    fun `an online song shows the quality of the stream that is actually playing`() = runTest {
        val online = testTrack(9, mimeType = null, bitDepth = null, sampleRateHz = null, bitrateKbps = null)
            .copy(source = TrackSource.YOUTUBE, uri = RemoteTrack.remoteUri(TrackSource.YOUTUBE, "wU26xVT_vBU"))
        library.tracks.value = listOf(online)
        controller.setQueue(listOf(online))
        val resolver = FakeStreamResolver().apply {
            served[TrackSource.YOUTUBE to "wU26xVT_vBU"] = ResolvedStream(
                StreamCandidate(ProviderId.NEWPIPE, "https://rr1.googlevideo.com/x", "audio/webm; codecs=\"opus\"", 160, 48_000),
            )
        }
        val viewModel = PlayerViewModel(
            controller,
            library,
            resolver,
            FakeAudioRouteMonitor(),
            FakeLyricsRepository(),
            features,
            FakeCastController(),
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.displayTrack.collect {} }

        val shown = viewModel.displayTrack.value
        assertEquals(160, shown?.bitrateKbps)
        // Opus 160 es lo mejor que da YouTube: Alta (con la tabla de MP3 salía Estándar o Baja).
        assertEquals(QualityLevel.HIGH, shown?.quality)
        assertEquals(ProviderId.NEWPIPE, viewModel.stream.value?.candidate?.provider)
    }

    @Test
    fun `lyrics are only looked up while the lyrics view is open`() = runTest {
        val repository = FakeLyricsRepository(Lyrics(LrcParser.parse("[00:01.00]Hola"), plain = null))
        val viewModel = PlayerViewModel(
            controller,
            library,
            FakeStreamResolver(),
            FakeAudioRouteMonitor(),
            repository,
            features,
            FakeCastController(),
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.lyrics.collect {} }

        assertEquals(LyricsUiState.Hidden, viewModel.lyrics.value)
        assertTrue(repository.requested.isEmpty())

        viewModel.setLyricsOpen(true)
        val ready = viewModel.lyrics.value as LyricsUiState.Ready
        assertEquals("Hola", ready.lyrics.synced.single().text)
        assertEquals(listOf(tracks[0].id), repository.requested)
    }

    @Test
    fun `a lossless file with an mp3 style cutoff is flagged as a possible conversion`() = runTest {
        features.put(
            TrackFeatures(
                trackId = tracks[0].id, bpm = 120f, beatStrength = 0.5f, key = 0, major = true, keyConfidence = 0.8f,
                energy = 0.5f, loudnessLufs = -10f, brightness = 0.5f, spectralCutoffHz = 16_000f,
                suspectedLossy = true, suspectedUpsampled = false, embedding = FloatArray(4), version = 1, analyzedAtMs = 0,
            ),
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.authenticity.collect {} }

        assertEquals(AuthenticityCheck(Authenticity.FROM_LOW_BITRATE_MP3, 16_000f), viewModel.authenticity.value)
    }
}
