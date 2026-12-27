package dev.angel.sonora.feature.settings

import dev.angel.sonora.core.domain.model.PerformanceMode
import dev.angel.sonora.core.domain.model.ThemeMode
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
    private val viewModel by lazy {
        SettingsViewModel(settings, scanner, FakeLibraryRepository(), artwork, FakeUpdateNotice())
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
    fun `scanning by hand also looks for the covers that were missing`() {
        viewModel.setFolderIncluded("Music/Podcasts/", included = false)
        assertEquals(0, scanner.scansAgain)
        viewModel.rescan()
        assertEquals(1, scanner.scansAgain)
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
