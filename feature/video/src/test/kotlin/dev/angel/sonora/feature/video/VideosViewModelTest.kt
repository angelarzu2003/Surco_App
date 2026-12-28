package dev.angel.sonora.feature.video

import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoPage
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoText
import dev.angel.sonora.core.domain.model.VideoTopic
import dev.angel.sonora.core.domain.model.WatchedVideo
import dev.angel.sonora.core.domain.repository.VideoHistory
import dev.angel.sonora.core.domain.repository.VideoSource
import dev.angel.sonora.core.domain.repository.VideoTopics
import dev.angel.sonora.core.testing.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VideosViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun video(id: String) = VideoResult(id, "Video $id", "Canal", durationMs = 60_000, thumbnailUrl = null)

    /** Páginas de búsqueda en memoria: [pages] en orden; [failing] simula que no hay conexión. */
    private class FakeVideoSource : VideoSource {
        var pages = listOf<List<VideoResult>>()
        var failing = false
        val searches = mutableListOf<String>()
        var corrected: String? = null
        var moreCalls = 0

        /** Mientras no se complete, "cargar más" espera (red lenta). */
        var gate: CompletableDeferred<Unit>? = null

        private fun page(index: Int) = VideoPage(pages[index], next = (index + 1).takeIf { it < pages.size }, corrected = corrected)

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

    /** Los temas en memoria; [renewed]: los que se volvieron a pedir. */
    private class FakeVideoTopics : VideoTopics {
        val saved = MutableStateFlow<List<VideoTopic>>(emptyList())
        val renewed = mutableListOf<String>()

        fun put(label: String, videos: List<VideoResult>, kind: VideoTopic.Kind = VideoTopic.Kind.SEARCH) =
            saved.update { listOf(VideoTopic(label, label, kind, System.currentTimeMillis(), videos = videos)) + it }

        override fun observe(): Flow<List<VideoTopic>> = saved
        override suspend fun searched(query: String, results: List<VideoResult>) = put(query, results)
        override suspend fun opened(video: VideoResult, related: List<VideoResult>) = put(video.title, related, VideoTopic.Kind.OPENED)
        override suspend fun renew(topic: VideoTopic, videos: List<VideoResult>) {
            renewed += topic.label
            saved.update { list -> list.map { if (it.key == topic.key) it.copy(videos = videos) else it } }
        }
        override suspend fun forget(topic: VideoTopic) = saved.update { list -> list.filterNot { it.key == topic.key } }
        override suspend fun clear(kind: VideoTopic.Kind) = saved.update { list -> list.filterNot { it.kind == kind } }
    }

    private val source = FakeVideoSource()
    private val history = FakeVideoHistory()
    private val topics = FakeVideoTopics()

    private fun viewModel() = VideosViewModel(source, history, topics)

    /** Lo que recomienda la pestaña ahora mismo. */
    private suspend fun VideosViewModel.feedNow(ready: (VideoFeedState) -> Boolean = { true }) = feed.filterNotNull().first(ready)

    @Test
    fun `what was searched is recommended afterwards, with the reason, and clearing the text goes back to it`() = runTest {
        source.pages = listOf(listOf(video("a"), video("b")))
        source.corrected = "shakira"
        val model = viewModel()
        model.setQuery("shakria")
        model.search()
        runCurrent()

        model.setQuery("")

        assertFalse("con el campo vacío ya no se ven los resultados", model.state.value.searched)
        val feed = model.feedNow { it.picks.isNotEmpty() }
        assertEquals("se recuerda bien escrito", listOf("shakira"), feed.searches.map { it.label })
        assertEquals(listOf("a", "b"), feed.picks.map { it.video.id })
        assertEquals("shakira", feed.picks.first().because.label)
    }

    @Test
    fun `a chip shows only its videos, watched ones included, and for you leaves them out`() = runTest {
        topics.put("gatos", listOf(video("g1"), video("g2")))
        topics.put("lofi", listOf(video("l1")))
        history.save(video("g1"), 1_000)
        val model = viewModel()

        val forYou = model.feedNow { it.picks.isNotEmpty() }
        assertEquals(setOf("g2", "l1"), forYou.picks.map { it.video.id }.toSet())

        model.select(forYou.searches.first { it.label == "gatos" })
        assertEquals(listOf("g1", "g2"), model.feedNow { it.selected != null }.picks.map { it.video.id })
    }

    @Test
    fun `pulling down asks YouTube at most once a minute`() = runTest {
        topics.put("gatos", listOf(video("viejo")))
        source.pages = listOf(listOf(video("n1")), listOf(video("n2")))
        val model = viewModel()
        model.feedNow { it.searches.isNotEmpty() }

        model.refresh()
        advanceUntilIdle()
        assertEquals(listOf("gatos"), topics.renewed)
        assertEquals("primero lo que no había salido", listOf("n2", "n1"), topics.saved.value.single().videos.map { it.id })

        model.refresh()
        advanceUntilIdle()
        assertEquals("la segunda vez solo cambia el orden", 1, source.searches.size)
        assertFalse(model.refreshing.value)
    }

    @Test
    fun `an unfinished video is offered to continue, but not one barely started`() = runTest {
        topics.put("gatos", listOf(video("g1")))
        history.watched.value = listOf(WatchedVideo(video("medio"), 30_000, System.currentTimeMillis()))
        val model = viewModel()
        assertEquals("medio", model.feedNow().resume?.video?.id)

        history.watched.value = listOf(WatchedVideo(video("casi"), 2_000, System.currentTimeMillis()))
        assertEquals(null, model.feedNow { it.resume == null }.resume)
    }

    @Test
    fun `clearing the searches or the history also forgets what was recommended because of them`() = runTest {
        topics.put("gatos", listOf(video("g1")))
        topics.put("Video x", listOf(video("r1")), VideoTopic.Kind.OPENED)
        val model = viewModel()

        model.clearSearches()
        assertEquals(listOf(VideoTopic.Kind.OPENED), topics.saved.value.map { it.kind })

        model.clearHistory()
        assertTrue(topics.saved.value.isEmpty())
    }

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
