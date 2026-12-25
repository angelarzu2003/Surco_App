package dev.angel.sonora.feature.settings

import androidx.lifecycle.viewModelScope
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.FakeUserDataFolder
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class DataFolderViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val settings = FakeSettingsRepository()
    private val folder = FakeUserDataFolder(hasAccess = true)
    private val viewModel by lazy { DataFolderViewModel(folder, settings) }

    @Test
    fun `leaving the history out saves, deletes the older copies and says so`() {
        viewModel.setHistoryInFolder(false)

        assertFalse(settings.current.value.historyInDataFolder)
        assertEquals(1, folder.saves)
        assertEquals(1, folder.clearedPrevious)
        assertEquals(FolderNotice.HISTORY_REMOVED, viewModel.notice.value)
        viewModel.onNoticeShown()
        assertNull(viewModel.notice.value)
    }

    @Test
    fun `if saving fails the older copies stay and the failure is shown`() {
        folder.failSaves = true
        viewModel.setHistoryInFolder(false)

        assertEquals(0, folder.clearedPrevious)
        assertEquals(FolderNotice.SAVE_FAILED, viewModel.notice.value)
    }

    @Test
    fun `leaving the screen does not leave the history in the older copies`() {
        val slow = CompletableDeferred<Unit>()
        folder.slow = slow
        viewModel.setHistoryInFolder(false)
        viewModel.viewModelScope.cancel()
        slow.complete(Unit)

        assertEquals(1, folder.clearedPrevious)
    }

    @Test
    fun `turning the history back on does not delete anything nor show a notice`() {
        viewModel.setHistoryInFolder(true)

        assertEquals(0, folder.clearedPrevious)
        assertNull(viewModel.notice.value)
    }

    @Test
    fun `the texts use the real folder name`() {
        folder.folderName = "Surco Exp"
        assertEquals("Surco Exp", viewModel.folderName)
    }
}
