package dev.angel.sonora.core.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.StreamFormat
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.NoOpTrackActions
import dev.angel.sonora.core.ui.actions.TrackActions
import dev.angel.sonora.core.ui.component.PlaylistDialog
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.format.qualityDescription
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es")
class ComponentsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `track row shows title, artist, duration and the lossless badge`() {
        var moreClicks = 0
        compose.setContent {
            SonoraTheme {
                TrackRow(
                    track = testTrack(1, title = "Luz de neón", artist = "Faros", durationMs = 225_000),
                    onClick = {},
                    onMoreClick = { moreClicks++ },
                )
            }
        }
        compose.onNodeWithText("Luz de neón").assertIsDisplayed()
        // El nombre va aparte de la duración: se puede tocar para abrir al artista.
        compose.onNodeWithText("Faros").assertIsDisplayed()
        compose.onNodeWithText(" · 3:45").assertIsDisplayed()
        compose.onNodeWithText("Sin pérdida").assertIsDisplayed()
        compose.onNodeWithContentDescription("Más opciones").performClick()
        assertEquals(1, moreClicks)
    }

    @Test
    fun `tapping the artist name opens the artist, tapping the row plays`() {
        val opened = mutableListOf<String>()
        var plays = 0
        val actions = object : TrackActions by NoOpTrackActions {
            override fun openArtist(name: String) {
                opened += name
            }
        }
        compose.setContent {
            SonoraTheme {
                CompositionLocalProvider(LocalTrackActions provides actions) {
                    TrackRow(track = online(testTrack(1, title = "Starboy", artist = "The Weeknd")), onClick = { plays++ })
                }
            }
        }
        compose.onNodeWithText("The Weeknd").performClick()
        assertEquals(listOf("The Weeknd"), opened)
        assertEquals("tocar el nombre no reproduce", 0, plays)
        compose.onNodeWithText("Starboy").performClick()
        assertEquals(1, plays)
        // El borde de abajo del título, pegado al nombre: la zona de 48 dp del nombre lo tapaba y abría al artista.
        compose.onNodeWithText("Starboy").performTouchInput { click(Offset(centerX, bottom - 2f)) }
        assertEquals(2, plays)
        assertEquals(listOf("The Weeknd"), opened)
    }

    /** Lo que ya tenías en el teléfono: el artista viene de sus etiquetas y puede no ser el nombre exacto. */
    @Test
    fun `the artist of a song from the phone is not a link`() {
        val opened = mutableListOf<String>()
        var plays = 0
        val actions = object : TrackActions by NoOpTrackActions {
            override fun openArtist(name: String) {
                opened += name
            }
        }
        compose.setContent {
            SonoraTheme {
                CompositionLocalProvider(LocalTrackActions provides actions) {
                    TrackRow(track = testTrack(1, title = "Starboy", artist = "The Weekend"), onClick = { plays++ })
                }
            }
        }
        compose.onNodeWithText("The Weekend").performClick()
        assertEquals(emptyList<String>(), opened)
        assertEquals("sin enlace, tocar el nombre reproduce como el resto de la fila", 1, plays)
    }

    private fun online(track: Track) = track.copy(source = TrackSource.YOUTUBE, uri = "youtube:abc${track.id.value}")

    @Test
    fun `with two artists the name asks which one`() {
        val opened = mutableListOf<String>()
        val actions = object : TrackActions by NoOpTrackActions {
            override fun openArtist(name: String) {
                opened += name
            }
        }
        compose.setContent {
            SonoraTheme {
                CompositionLocalProvider(LocalTrackActions provides actions) {
                    TrackRow(track = online(testTrack(1, artist = "The Weeknd feat. Daft Punk")), onClick = {})
                }
            }
        }
        compose.onNodeWithText("The Weeknd feat. Daft Punk").performClick()
        compose.onNodeWithText("Daft Punk").performClick()
        assertEquals(listOf("Daft Punk"), opened)
    }

    @Test
    fun `unknown artist and lossy songs show no badge`() {
        compose.setContent {
            SonoraTheme {
                TrackRow(
                    track = testTrack(1, artist = "", mimeType = "audio/mpeg", bitDepth = null, bitrateKbps = 320),
                    onClick = {},
                )
            }
        }
        compose.onNodeWithText("Artista desconocido").assertIsDisplayed()
        compose.onNodeWithText(" · 3:20").assertIsDisplayed()
        compose.onNodeWithText("Alta").assertDoesNotExist()
    }

    @Test
    fun `quality text matches the plan format`() {
        compose.setContent {
            SonoraTheme {
                Text(qualityDescription(testTrack(1, bitDepth = 24, sampleRateHz = 96_000), null).orEmpty())
                Text(
                    qualityDescription(
                        track = null,
                        format = StreamFormat("audio/mpeg", 44_100, 128, 2),
                    ).orEmpty(),
                )
            }
        }
        compose.onNodeWithText("FLAC · 24-bit / 96 kHz · Hi-Res").assertIsDisplayed()
        compose.onNodeWithText("MP3 · 128 kbps · Baja").assertIsDisplayed()
    }

    @Test
    fun `playlist dialog only allows creating with a name`() {
        var created: Pair<String, String>? = null
        compose.setContent {
            SonoraTheme {
                PlaylistDialog(
                    title = "Nueva lista",
                    confirmLabel = "Crear",
                    onConfirm = { name, description -> created = name to description },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("Crear").assertIsNotEnabled()
        compose.onNodeWithText("Nombre").performTextInput("Para correr")
        compose.onNodeWithText("Crear").assertIsEnabled().performClick()
        assertEquals("Para correr" to "", created)
    }
}
