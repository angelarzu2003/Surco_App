package dev.angel.sonora.feature.video

import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoPage
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoText
import dev.angel.sonora.core.domain.model.WatchedVideo
import dev.angel.sonora.core.domain.repository.VideoHistory
import dev.angel.sonora.core.domain.repository.VideoSource
import dev.angel.sonora.core.testing.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VideoSearchViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun video(id: String) = VideoResult(id, "Video $id", "Canal", durationMs = 60_000, thumbnailUrl = null)

    /** Páginas de búsqueda en memoria: [pages] en orden; [failing] simula que no hay conexión. */
    private class FakeVideoSource : VideoSource {
        var pages = listOf<List<VideoResult>>()
        var failing = false
        val searches = mutableListOf<String>()
        var moreCalls = 0

        /** Mientras no se complete, "cargar más" espera (red lenta). */
        var gate: CompletableDeferred<Unit>? = null

        private fun page(index: Int) = VideoPage(pages[index], next = (index + 1).takeIf { it < pages.size })

        override suspend fun search(query: String): VideoPage {
            searches += query
            if (failing) throw IOException("sin red")
            return page(0)
        }

        override suspend fun more(page: VideoPage): VideoPage {
            moreCalls++
            gate?.await()
            if (failing) throw IOException("sin red")
            return page(page.next as Int)
        }

        override suspend fun details(id: String): VideoDetails = throw IOException("no se usa en la búsqueda")

        override suspend fun text(id: String, languageCode: String): VideoText? = null
    }

    private class FakeVideoHistory : VideoHistory {
        val watched = MutableStateFlow<List<WatchedVideo>>(emptyList())

        override fun observe(): Flow<List<WatchedVideo>> = watched
        override suspend fun position(id: String): Long? = watched.value.firstOrNull { it.video.id == id }?.positionMs
        override suspend fun save(video: VideoResult, positionMs: Long) = watched.update { it + WatchedVideo(video, positionMs, 0L) }
        override suspend fun remove(id: String) = watched.update { list -> list.filterNot { it.video.id == id } }
        override suspend fun clear() = watched.update { emptyList() }
    }

    private val source = FakeVideoSource()
    private val history = FakeVideoHistory()

    private fun viewModel() = VideoSearchViewModel(source, history)

    @Test
    fun `an empty query does not search`() = runTest {
        val model = viewModel()
        model.setQuery("   ")

        model.search()

        assertTrue(source.searches.isEmpty())
        assertFalse(model.state.value.searched)
    }

    @Test
    fun `searching shows the first page and whether there is more`() = runTest {
        source.pages = listOf(listOf(video("a"), video("b")), listOf(video("c")))
        val model = viewModel()
        model.setQuery("  lofi  ")

        model.search()

        val state = model.state.value
        assertEquals("se busca sin los espacios de los lados", listOf("lofi"), source.searches)
        assertEquals(listOf("a", "b"), state.results.map { it.id })
        assertTrue(state.searched)
        assertTrue(state.hasMore)
        assertFalse(state.searching)
        assertFalse(state.searchFailed)
    }

    @Test
    fun `a search that fails offers to retry instead of saying there are no results`() = runTest {
        source.failing = true
        val model = viewModel()
        model.setQuery("lofi")

        model.search()

        val state = model.state.value
        assertTrue(state.searchFailed)
        assertTrue(state.results.isEmpty())
        assertFalse(state.searching)
    }

    @Test
    fun `typing again forgets that the previous text was already searched`() = runTest {
        source.pages = listOf(emptyList())
        val model = viewModel()
        model.setQuery("lofi")
        model.search()

        model.setQuery("lofi hip")

        assertFalse(model.state.value.searched)
    }

    @Test
    fun `reaching the end adds the next page without repeating videos`() = runTest {
        source.pages = listOf(listOf(video("a"), video("b")), listOf(video("b"), video("c")))
        val model = viewModel()
        model.setQuery("lofi")
        model.search()

        model.loadMore()

        val state = model.state.value
        assertEquals(listOf("a", "b", "c"), state.results.map { it.id })
        assertFalse(state.hasMore)
        assertFalse(state.loadingMore)
    }

    @Test
    fun `there is nothing more to ask for after the last page`() = runTest {
        source.pages = listOf(listOf(video("a")))
        val model = viewModel()
        model.setQuery("lofi")
        model.search()

        model.loadMore()

        assertEquals(0, source.moreCalls)
        assertEquals(listOf("a"), model.state.value.results.map { it.id })
    }

    @Test
    fun `a next page that fails keeps what was already shown`() = runTest {
        source.pages = listOf(listOf(video("a")), listOf(video("b")))
        val model = viewModel()
        model.setQuery("lofi")
        model.search()
        source.failing = true

        model.loadMore()

        val state = model.state.value
        assertEquals(listOf("a"), state.results.map { it.id })
        assertFalse(state.loadingMore)

        source.failing = false
        model.loadMore()

        assertTrue("al volver la red se puede pedir otra vez", state.hasMore)
        assertEquals(listOf("a", "b"), model.state.value.results.map { it.id })
    }

    @Test
    fun `videos can be removed from the history one by one or all at once`() = runTest {
        history.save(video("a"), 1_000)
        history.save(video("b"), 2_000)
        val model = viewModel()

        model.removeFromHistory("a")
        assertEquals(listOf("b"), history.watched.value.map { it.video.id })

        model.clearHistory()
        assertTrue(history.watched.value.isEmpty())
    }

    @Test
    fun `a video YouTube lists twice shows once`() = runTest {
        source.pages = listOf(listOf(video("a"), video("a"), video("b")), listOf(video("c"), video("c"), video("b")))
        val model = viewModel()
        model.setQuery("gatos")
        model.search()
        runCurrent()
        model.loadMore()
        runCurrent()

        assertEquals(listOf("a", "b", "c"), model.state.value.results.map { it.id })
    }

    @Test
    fun `searching while more results load does not block loading more later`() = runTest {
        source.pages = listOf(listOf(video("a")), listOf(video("b")))
        source.gate = CompletableDeferred()
        val model = viewModel()
        model.setQuery("gatos")
        model.search()
        runCurrent()
        model.loadMore()
        runCurrent()
        model.setQuery("perros")
        model.search()
        runCurrent()

        assertFalse(model.state.value.loadingMore)
        source.gate = null
        model.loadMore()
        runCurrent()
        assertEquals(listOf("a", "b"), model.state.value.results.map { it.id })
    }
}
