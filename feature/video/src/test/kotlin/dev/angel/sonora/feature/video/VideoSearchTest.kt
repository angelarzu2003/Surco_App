package dev.angel.sonora.feature.video

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.ui.theme.SonoraTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoSearchTest {

    @get:Rule
    val compose = createComposeRule()

    private val videos = List(30) { VideoResult("v$it", "Video $it", "Canal", durationMs = 60_000, thumbnailUrl = null) }
    private var state by mutableStateOf(VideoSearchState(query = "lofi", results = videos, searched = true, hasMore = true))
    private var asked by mutableIntStateOf(0)

    @Test
    fun `without connection the next page is asked for once, wherever the list stops`() {
        compose.setContent {
            val scope = rememberCoroutineScope()
            SonoraTheme {
                Search(
                    onLoadMore = {
                        asked++
                        state = state.copy(loadingMore = true)
                        // No hay red: falla enseguida y quedan los mismos resultados.
                        scope.launch {
                            delay(FAILS_AFTER_MS)
                            state = state.copy(loadingMore = false)
                        }
                    },
                )
            }
        }

        var most = 0
        videos.indices.drop(NEAR_THE_END).forEach { first ->
            val before = asked
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(first)
            repeat(SECONDS) {
                compose.mainClock.advanceTimeBy(1_000)
                compose.waitForIdle()
            }
            assertTrue("parada en la $first se pidió ${asked - before} veces", asked - before <= 1)
            most = maxOf(most, asked - before)
        }
        assertTrue("al llegar al final sí se pide", most == 1)
    }

    @Composable
    private fun Search(onLoadMore: () -> Unit) = VideoSearch(
        state = state,
        watched = emptyList(),
        onQueryChange = {},
        onSearch = {},
        onLoadMore = onLoadMore,
        onOpen = {},
        onRemove = {},
        onClearHistory = {},
        onBack = {},
        onDownloaded = {},
    )

    private companion object {
        const val FAILS_AFTER_MS = 100L
        const val SECONDS = 2
        const val NEAR_THE_END = 18
    }
}
