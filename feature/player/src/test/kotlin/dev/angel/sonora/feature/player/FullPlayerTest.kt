package dev.angel.sonora.feature.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.QueueItem
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.testing.FakeAudioRouteMonitor
import dev.angel.sonora.core.testing.FakeAudioSpectrum
import dev.angel.sonora.core.testing.FakeCastController
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeLyricsRepository
import dev.angel.sonora.core.testing.FakePlayQueue
import dev.angel.sonora.core.testing.FakePlaybackController
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.FakeStreamResolver
import dev.angel.sonora.core.testing.FakeTrackFeaturesStore
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.core.ui.actions.LocalReorderLocked
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es")
class FullPlayerTest {

    @get:Rule
    val compose = createComposeRule()

    private val tracks = listOf(
        testTrack(1, title = "Marea alta", artist = "Faros", bitDepth = 24, sampleRateHz = 96_000),
        testTrack(2, title = "Ruta 66"),
    )
    private val features = FakeTrackFeaturesStore()
    private val controller = FakePlaybackController().apply { setQueue(tracks, currentIndex = 0) }
    private val library = FakeLibraryRepository().apply { this.tracks.value = this@FullPlayerTest.tracks }

    /** Fuera de la composición, como el resto de los ViewModels de la prueba. */
    private val queueTracks by lazy { QueueViewModel(controller, library, NoDiscovery) }
    private val mixer by lazy { QueueMixViewModel(controller, FakePlayQueue(), features, FakeSettingsRepository()) }

    @Test
    fun `shows the song, opens the quality options of what plays and reacts to the controls`() {
        var collapsed = false
        var qualityOf: TrackId? = null
        var qualityOpened = 0
        val viewModel =
            PlayerViewModel(
                controller,
                library,
                FakeStreamResolver(),
                FakeAudioRouteMonitor(),
                FakeLyricsRepository(),
                features,
                FakeCastController(),
            )
        val visualizer = VisualizerViewModel(FakeSettingsRepository(), FakeAudioSpectrum())
        compose.setContent {
            SonoraTheme {
                FullPlayer(
                    onCollapse = { collapsed = true },
                    viewModel = viewModel,
                    visualizer = visualizer,
                    mixer = mixer,
                    queueTracks = queueTracks,
                    onQualityOptions = { qualityOf = it.id },
                    onQuality = { qualityOpened++ },
                )
            }
        }

        compose.onNodeWithText("Marea alta").assertIsDisplayed()
        compose.onNodeWithText("Faros").assertIsDisplayed()
        // Desde 2.0.67 los datos del archivo no van bajo el artista. 3.0.2: debajo de la línea solo el nivel, y tocarlo
        // abre el cuadro con todo; las opciones de calidad siguen en el botón de arriba (2.0.88).
        compose.onNodeWithText("FLAC · 24-bit / 96 kHz · Hi-Res").assertDoesNotExist()
        compose.onNodeWithContentDescription("Calidad de audio: Hi-Res").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Opciones de calidad").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, qualityOpened)
        assertEquals(tracks[0].id, qualityOf)

        // Pantalla pequeña por defecto de Robolectric (320×470 dp): los controles deben verse igual.
        compose.onNodeWithContentDescription("Reproducir").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Siguiente").performClick()
        compose.onNodeWithContentDescription("Aleatorio desactivado").performClick()
        compose.onNodeWithContentDescription("Repetir desactivado").performClick()
        compose.waitForIdle()
        assertEquals(listOf("togglePlayPause", "skipNext", "toggleShuffle", "cycleRepeatMode"), controller.calls)

        compose.onNodeWithContentDescription("Me gusta").performClick()
        compose.waitForIdle()
        // Es un interruptor: TalkBack dice "Me gusta, activado".
        compose.onNodeWithContentDescription("Me gusta").assertIsOn()

        compose.onNodeWithContentDescription("Minimizar reproductor").performClick()
        compose.waitForIdle()
        assertTrue(collapsed)
    }

    @Test
    @Config(qualifiers = "es-w411dp-h891dp")
    fun `swiping the cover left plays the next song and right the previous one`() {
        // En la segunda de tres: hay anterior y siguiente.
        controller.setQueue(tracks + testTrack(3, title = "Faro"), currentIndex = 1)
        val viewModel =
            PlayerViewModel(
                controller,
                library,
                FakeStreamResolver(),
                FakeAudioRouteMonitor(),
                FakeLyricsRepository(),
                features,
                FakeCastController(),
            )
        val visualizer = VisualizerViewModel(FakeSettingsRepository(), FakeAudioSpectrum())
        compose.setContent {
            SonoraTheme {
                FullPlayer(onCollapse = {
                }, viewModel = viewModel, visualizer = visualizer, mixer = mixer, queueTracks = queueTracks)
            }
        }

        val cover = compose.onNodeWithTag(ARTWORK_TAG)
        cover.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        cover.performTouchInput { swipeRight() }
        compose.waitForIdle()
        // Un toque corto no cambia nada.
        cover.performTouchInput { swipeLeft(startX = centerX, endX = centerX - 20f) }
        compose.waitForIdle()
        assertEquals(listOf("skipNext", "playQueueItem(0)"), controller.calls)
    }

    @Test
    @Config(qualifiers = "es-w411dp-h891dp")
    fun `swiping up brings the queue up with the finger and swiping it down hides it`() {
        val viewModel =
            PlayerViewModel(
                controller,
                library,
                FakeStreamResolver(),
                FakeAudioRouteMonitor(),
                FakeLyricsRepository(),
                features,
                FakeCastController(),
            )
        val visualizer = VisualizerViewModel(FakeSettingsRepository(), FakeAudioSpectrum())
        compose.setContent {
            SonoraTheme {
                FullPlayer(onCollapse = {
                }, viewModel = viewModel, visualizer = visualizer, mixer = mixer, queueTracks = queueTracks)
            }
        }

        compose.onNodeWithTag(QUEUE_PANEL_TAG).assertDoesNotExist()
        compose.onNodeWithTag(ARTWORK_TAG).performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithTag(QUEUE_PANEL_TAG).assertIsDisplayed()
        compose.onNodeWithText("Ruta 66").assertIsDisplayed()

        compose.onNodeWithTag(QUEUE_PANEL_TAG).performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onNodeWithTag(QUEUE_PANEL_TAG).assertDoesNotExist()
        // Subir la cola no cambia de canción ni minimiza el reproductor.
        assertEquals(emptyList<String>(), controller.calls)
    }

    @Test
    fun `mini player opens the full player`() {
        var expanded = false
        val viewModel =
            PlayerViewModel(
                controller,
                library,
                FakeStreamResolver(),
                FakeAudioRouteMonitor(),
                FakeLyricsRepository(),
                features,
                FakeCastController(),
            )
        compose.setContent {
            SonoraTheme {
                MiniPlayer(onExpand = { expanded = true }, viewModel = viewModel)
            }
        }
        compose.onNodeWithText("Marea alta").performClick()
        compose.waitForIdle()
        assertTrue(expanded)
    }

    @Test
    fun `with the order locked the queue cannot be dragged but songs move from their menu`() {
        val queue = PlaybackState(
            queue = (1..3).map { QueueItem("k$it", TrackId(it.toLong()), "Canción $it", "Artista", null, 1_000) },
            currentIndex = 0,
        )
        val moves = mutableListOf<Pair<Int, Int>>()
        compose.setContent {
            SonoraTheme {
                CompositionLocalProvider(LocalReorderLocked provides true) {
                    QueueList(
                        state = queue,
                        onPlay = {},
                        onMove = { from, to -> moves += from to to },
                        onRemove = {},
                        queue = queueTracks,
                    )
                }
            }
        }
        compose.onAllNodesWithContentDescription("Arrastrar para reordenar").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Más opciones")[2].performClick()
        compose.onNodeWithText("Mover al principio").performClick()
        assertEquals(listOf(2 to 0), moves)
    }

    @Test
    fun `swiping the song that plays in the queue does not start it over, and tapping still does`() {
        val queue = PlaybackState(
            queue = (1..3).map { QueueItem("k$it", TrackId(it.toLong()), "Canción $it", "Artista", null, 1_000) },
            currentIndex = 0,
        )
        val calls = mutableListOf<String>()
        compose.setContent {
            SonoraTheme {
                QueueList(
                    state = queue,
                    onPlay = { calls += "suena $it" },
                    onMove = { _, _ -> },
                    onRemove = { calls += "quita $it" },
                    queue = queueTracks,
                )
            }
        }

        compose.onNodeWithText("Canción 1").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals("la que suena no se quita ni vuelve a empezar", emptyList<String>(), calls)

        compose.onNodeWithText("Canción 2").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("Canción 1").performClick()
        assertEquals(listOf("quita 1", "suena 0"), calls)
    }
}
