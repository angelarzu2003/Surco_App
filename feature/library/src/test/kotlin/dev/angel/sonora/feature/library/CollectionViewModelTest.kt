package dev.angel.sonora.feature.library

import androidx.lifecycle.SavedStateHandle
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.FakeDownloader
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val catalog = FakeOnlineCatalog().apply {
        results[TrackSource.AUDIUS] =
            listOf(RemoteTrack(TrackSource.AUDIUS, "a1", "Faros al sur", "Faros", durationMs = 200_000, album = "Costa"))
    }
    private val artist by lazy {
        CollectionViewModel(
            SavedStateHandle(mapOf(CollectionArgs.TYPE to CollectionType.ARTIST.name, CollectionArgs.VALUE to "Faros")),
            FakeLibraryRepository(),
            catalog,
            FakeDownloader(),
        )
    }

    /** Los álbumes que se ven, en orden, desde que se entra a la página hasta que se sale. */
    private fun TestScope.visit(): List<List<String>> {
        val seen = mutableListOf<List<String>>()
        val screen = launch { artist.albums.collect { albums -> seen += albums.map { it.title } } }
        advanceUntilIdle()
        screen.cancel()
        advanceTimeBy(ANOTHER_SCREEN_MS)
        return seen
    }

    @Test
    fun `coming back from an album does not hide the ones found online nor looks for them again`() = runTest {
        assertEquals(listOf("Costa"), visit().last())

        assertEquals(listOf(listOf("Costa")), visit())
        assertEquals(listOf("Faros"), catalog.searches)
    }

    @Test
    fun `with a source that did not answer it looks again`() = runTest {
        catalog.failing = setOf(TrackSource.AUDIUS)
        assertEquals(emptyList<String>(), visit().last())

        catalog.failing = emptySet()
        assertEquals(listOf("Costa"), visit().last())
    }

    private companion object {
        const val ANOTHER_SCREEN_MS = 60_000L
    }
}
