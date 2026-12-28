package dev.angel.sonora.feature.video

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.VideoPick
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoTopic
import dev.angel.sonora.core.domain.model.WatchedVideo
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-w400dp-h900dp")
class VideosScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private fun video(id: String) = VideoResult(id, "Video $id", "Canal", durationMs = 60_000, thumbnailUrl = null)
    private val shakira = VideoTopic("s:shakira", "shakira", VideoTopic.Kind.SEARCH, usedAtMs = 0, videos = listOf(video("a")))
    private var feed by mutableStateOf(VideoFeedState())
    private var playing by mutableStateOf<String?>(null)
    private val opened = mutableListOf<String>()
    private val searched = mutableListOf<String>()
    private var submitted = 0

    private fun show() = compose.setContent {
        SonoraTheme {
            VideosScreen(
                search = VideoSearchState(),
                feed = feed,
                actions = VideosActions(
                    open = { opened += it },
                    search = { submitted++ },
                    searchFor = { searched += it },
                    select = { feed = feed.copy(selected = it) },
                ),
                playing = playing,
            )
        }
    }

    @Test
    fun `without searches it says what will show up here`() {
        show()
        compose.onNodeWithText("Busca un video o pega un enlace").assertIsDisplayed()
        compose.onNodeWithText("todo se queda en tu teléfono", substring = true).assertIsDisplayed()
    }

    @Test
    fun `searching leaves the field so the keyboard does not come back over the small video`() {
        show()
        val field = compose.onNode(hasSetTextAction())
        field.performClick()
        field.assertIsFocused()
        field.performImeAction()
        field.assertIsNotFocused()
        assertEquals(1, submitted)
    }

    @Test
    fun `each recommendation says why it is there and opens its video`() {
        feed = VideoFeedState(listOf(shakira), picks = listOf(VideoPick(video("a"), shakira)))
        show()
        compose.onNodeWithText("Porque buscaste «shakira»").assertIsDisplayed()
        compose.onNodeWithText("Video a").performClick()
        assertEquals(listOf("a"), opened)
    }

    @Test
    fun `choosing a search offers to look for more of it`() {
        feed = VideoFeedState(listOf(shakira), picks = listOf(VideoPick(video("a"), shakira)))
        show()
        compose.onNodeWithText("shakira").performClick()
        compose.onNodeWithText("Buscar más de «shakira»").performClick()
        assertEquals(listOf("shakira"), searched)
    }

    @Test
    fun `the unfinished video is offered unless it is the one already open`() {
        feed = VideoFeedState(resume = WatchedVideo(video("m"), positionMs = 30_000, watchedAtMs = 0))
        show()
        compose.onNodeWithText("Sigue donde ibas · 0:30").assertIsDisplayed()
        playing = "m"
        compose.onNodeWithText("Sigue donde ibas · 0:30").assertDoesNotExist()
    }
}
