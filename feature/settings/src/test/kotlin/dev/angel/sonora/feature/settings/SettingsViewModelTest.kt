package dev.angel.sonora.feature.settings

import dev.angel.sonora.core.domain.model.CachedLyrics
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.PerformanceMode
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.LyricsCache
import dev.angel.sonora.core.testing.FakeArtworkFixer
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeLibraryScanner
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.FakeUpdateNotice
import dev.angel.sonora.core.testing.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val settings = FakeSettingsRepository()
    private val scanner = FakeLibraryScanner()
    private val artwork = FakeArtworkFixer()
    private val lyrics = object : LyricsCache {
        var forgets = 0
        override suspend fun get(id: TrackId): CachedLyrics? = null
        override suspend fun put(id: TrackId, lyrics: CachedLyrics) = Unit
        override suspend fun forgetMissing() {
            forgets++
        }
    }
    private val viewModel by lazy {
        SettingsViewModel(settings, scanner, FakeLibraryRepository(), artwork, FakeUpdateNotice(), lyrics)
    }

    @Test
    fun `adding a lyrics source asks it again for songs remembered without lyrics`() {
        viewModel.setLyricsSources(listOf(LyricsSource.LRCLIB))
        assertEquals(0, lyrics.forgets) // quitar o reordenar no hace falta volver a preguntar

        viewModel.setLyricsSources(listOf(LyricsSource.LYRICS_PLUS, LyricsSource.LRCLIB))
        assertEquals(listOf(LyricsSource.LYRICS_PLUS, LyricsSource.LRCLIB), settings.current.value.lyricsSources)
        assertEquals(1, lyrics.forgets)
    }

    @Test
    fun `excluding a folder saves it and rescans the library`() {
        viewModel.setFolderIncluded("Music/Podcasts/", included = false)
        assertEquals(setOf("Music/Podcasts/"), settings.current.value.excludedFolders)
        assertEquals(1, scanner.scans)

        viewModel.setFolderIncluded("Music/Podcasts/", included = true)
        assertTrue(settings.current.value.excludedFolders.isEmpty())
        assertEquals(2, scanner.scans)
    }

    @Test
    fun `theme and crossfade are saved`() {
        viewModel.setThemeMode(ThemeMode.SYSTEM)
        viewModel.setCrossfadeSeconds(8)
        assertEquals(ThemeMode.SYSTEM, settings.current.value.themeMode)
        assertEquals(8, settings.current.value.crossfadeSeconds)
    }

    @Test
    fun `music folders go through the scanner`() {
        viewModel.addFolder("tree-a")
        viewModel.replaceFolder("tree-a", "tree-b")
        viewModel.removeFolder("tree-b")
        assertEquals(listOf("tree-a"), scanner.added)
        assertEquals(listOf("tree-a" to "tree-b"), scanner.replaced)
        assertEquals(listOf("tree-b"), scanner.removed)
    }

    @Test
    fun `performance mode is saved`() {
        viewModel.setPerformanceMode(PerformanceMode.ECO)
        assertEquals(PerformanceMode.ECO, settings.current.value.performanceMode)
    }

    @Test
    fun `finding artwork starts the search`() {
        viewModel.findArtwork()
        assertEquals(1, artwork.starts)
    }
}
