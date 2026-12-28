package dev.angel.sonora.feature.video

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-w400dp-h900dp")
class VideoDetailsPaneTest {

    @get:Rule
    val compose = createComposeRule()

    private var audioOnly = 0

    private fun show(state: VideoUiState) = compose.setContent {
        SonoraTheme {
            VideoDetailsPane(
                state,
                DetailsActions(
                    qualityLabel = null,
                    onQuality = null,
                    onRetry = {},
                    onOpen = {},
                    onAudioOnly = { audioOnly++ },
                    onSeek = {},
                    onDownload = {},
                    onFloatingWindow = {},
                    onCast = {},
                ),
            )
        }
    }

    @Test
    fun `when YouTube pauses the videos on this network it says so and does not offer what cannot work`() {
        show(VideoUiState(opened = "a", failed = true, paused = true))
        compose.onNodeWithText("YouTube no deja ver videos por ahora").assertIsDisplayed()
        compose.onNodeWithText("Reintentar").assertIsDisplayed()
        compose.onNodeWithText("Abrir en YouTube").assertIsDisplayed()
        compose.onNodeWithText("Solo audio").assertDoesNotExist()
        compose.onNodeWithText("Transmitir").assertDoesNotExist()
    }

    @Test
    fun `audio only is one touch away and shows when it is on`() {
        val details = VideoDetails(
            id = "a",
            title = "Ojos así",
            channel = "Shakira",
            durationMs = 60_000,
            description = "",
            thumbnailUrl = null,
            views = null,
            streams = emptyList(),
            audio = null,
            muxed = null,
            hlsUrl = null,
            related = emptyList(),
        )
        show(VideoUiState(opened = "a", details = details, audioOnly = true))
        compose.onNodeWithText("Ojos así").assertIsDisplayed()
        compose.onNodeWithText("Solo audio").assertIsSelected().performClick()
        assertEquals(1, audioOnly)
    }
}
