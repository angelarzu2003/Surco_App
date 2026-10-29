package dev.angel.sonora.core.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.StreamFormat
import dev.angel.sonora.core.testing.testTrack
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
        compose.onNodeWithText("Faros · 3:45").assertIsDisplayed()
        compose.onNodeWithText("Sin pérdida").assertIsDisplayed()
        compose.onNodeWithContentDescription("Más opciones").performClick()
        assertEquals(1, moreClicks)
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
        compose.onNodeWithText("Artista desconocido · 3:20").assertIsDisplayed()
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
