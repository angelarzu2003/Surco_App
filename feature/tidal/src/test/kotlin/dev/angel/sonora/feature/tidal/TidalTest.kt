package dev.angel.sonora.feature.tidal

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TidalTest {

    private val account = FakeAccount()
    private val player = FakePlayer()
    private val songs = listOf(track("1"), track("2"), track("3"))
    private val catalog = object : TidalCatalog {
        var answer: Result<List<TidalTrack>> = Result.success(songs)

        override suspend fun search(query: String) = answer
    }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a login answer nobody asked for is ignored`() {
        val viewModel = TidalViewModel(account, catalog, player)
        viewModel.finishLogin("code=ajeno")
        assertEquals(emptyList<String>(), account.finished)
        viewModel.startLogin()
        viewModel.finishLogin("code=propio")
        viewModel.finishLogin("code=repetido")
        assertEquals(listOf("code=propio"), account.finished)
        assertEquals(true, viewModel.state.value.loggedIn)
    }

    @Test
    fun `a rejected login says so and can be retried`() {
        account.accepts = false
        val viewModel = TidalViewModel(account, catalog, player)
        viewModel.startLogin()
        viewModel.finishLogin("error=access_denied")
        assertEquals(false, viewModel.state.value.loggedIn)
        assertEquals(true, viewModel.state.value.loginFailed)
        viewModel.startLogin()
        assertEquals(false, viewModel.state.value.loginFailed)
    }

    @Test
    fun `plays in order and prepares the next song`() {
        val viewModel = searched()
        viewModel.play(songs[0])
        assertEquals("1" to "2", player.played.last())
        player.playback.value = TidalPlayback(trackId = "2")
        assertEquals(songs[1], viewModel.state.value.current)
        assertEquals("3", player.next)
        player.playback.value = TidalPlayback(trackId = "3")
        assertNull(player.next)
    }

    @Test
    fun `a failed search keeps the last results`() {
        val viewModel = searched()
        catalog.answer = Result.failure(java.io.IOException("sin red"))
        viewModel.search()
        assertEquals(true, viewModel.state.value.searchFailed)
        assertEquals(songs, viewModel.state.value.results)
    }

    @Test
    fun `logging out forgets everything`() {
        val viewModel = searched()
        viewModel.play(songs[0])
        viewModel.logout()
        assertEquals(TidalUiState(loggedIn = false), viewModel.state.value)
    }

    @Test
    fun `reads the songs in search order and skips incomplete ones`() {
        val found = parseTidalTracks(ANSWER)
        assertEquals(listOf("20", "10"), found.map { it.id })
        assertEquals(TidalTrack("20", "Uno (Remix)", "Ana, Beto", 178_000, "https://x/320.jpg"), found[0])
        assertEquals(TidalTrack("10", "Dos", "", 0, null), found[1])
        assertEquals(emptyList<TidalTrack>(), parseTidalTracks("{}"))
    }

    @Test
    fun `the quality label only says what TIDAL gave`() {
        assertEquals("FLAC · 24-bit · 96 kHz", qualityLabel(TidalQuality("flac", 24, 96_000, false)))
        assertEquals("FLAC · 16-bit · 44.1 kHz", qualityLabel(TidalQuality("FLAC", 16, 44_100, false)))
        assertEquals("AAC", qualityLabel(TidalQuality("aac", null, 0, true)))
        assertEquals("", qualityLabel(TidalQuality(null, null, null, false)))
    }

    private fun searched() = TidalViewModel(account, catalog, player).apply {
        setQuery("algo")
        search()
    }

    private fun track(id: String) = TidalTrack(id, "T$id", "A", 1_000, null)

    private class FakeAccount : TidalAccount {
        var accepts = true
        val finished = mutableListOf<String>()
        override val available = true

        override suspend fun isLoggedIn() = false

        override fun loginUrl() = "https://login.tidal.com"

        override suspend fun finishLogin(query: String): Boolean {
            finished += query
            return accepts
        }

        override suspend fun logout() = Unit
    }

    private class FakePlayer : TidalPlayer {
        override val playback = MutableStateFlow(TidalPlayback())
        val played = mutableListOf<Pair<String, String?>>()
        var next: String? = null

        override fun play(track: TidalTrack, next: TidalTrack?) {
            played += track.id to next?.id
            this.next = next?.id
            playback.value = TidalPlayback(trackId = track.id)
        }

        override fun setNext(track: TidalTrack?) {
            next = track?.id
        }

        override fun toggle() = Unit

        override fun seek(positionMs: Long) = Unit

        override fun positionMs() = 0L

        override fun stop() = Unit
    }

    private companion object {
        val ANSWER = """
            {"data":[{"id":"s","type":"searchResults","relationships":{"tracks":{"data":[
              {"id":"20","type":"tracks"},{"id":"99","type":"tracks"},{"id":"10","type":"tracks"},{"id":"30","type":"tracks"}]}}}],
             "included":[
              {"id":"10","type":"tracks","attributes":{"title":"Dos"}},
              {"id":"30","type":"tracks","attributes":{}},
              {"id":"20","type":"tracks","attributes":{"title":"Uno","version":"Remix","duration":"PT2M58S"},
               "relationships":{"artists":{"data":[{"id":"a","type":"artists"},{"id":"b","type":"artists"}]},
                                "albums":{"data":[{"id":"c","type":"albums"}]}}},
              {"id":"a","type":"artists","attributes":{"name":"Ana"}},
              {"id":"b","type":"artists","attributes":{"name":"Beto"}},
              {"id":"c","type":"albums","relationships":{"coverArt":{"data":[{"id":"d","type":"artworks"}]}}},
              {"id":"d","type":"artworks","attributes":{"files":[
                {"href":"https://x/640.jpg","meta":{"width":640}},{"href":"https://x/320.jpg","meta":{"width":320}},
                {"href":"https://x/80.jpg","meta":{"width":80}}]}}]}
        """.trimIndent()
    }
}
