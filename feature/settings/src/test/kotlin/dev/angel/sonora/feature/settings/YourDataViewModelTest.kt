package dev.angel.sonora.feature.settings

import androidx.lifecycle.viewModelScope
import dev.angel.sonora.core.domain.recommendation.AnalysisScheduler
import dev.angel.sonora.core.domain.repository.AutoBackupControl
import dev.angel.sonora.core.domain.repository.BackupPreview
import dev.angel.sonora.core.domain.repository.BackupSummary
import dev.angel.sonora.core.domain.repository.LibraryBackup
import dev.angel.sonora.core.testing.FakeRecommender
import dev.angel.sonora.core.testing.FakeSearchHistory
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Lo que se pide en "Tus datos" termina aunque se salga de la pantalla. */
class YourDataViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val slow = CompletableDeferred<Unit>()
    private val recommender = FakeRecommender().apply { slow = this@YourDataViewModelTest.slow }
    private val searches = FakeSearchHistory()
    private val imported = mutableListOf<String>()

    private val backup = object : LibraryBackup {
        override val canSaveToDevice = true
        override suspend fun export(destination: String) = BackupSummary(0, 0)
        override suspend fun saveToDevice() = BackupSummary(0, 0)
        override suspend fun inspect(source: String) = BackupPreview(0, 0, 0)
        override suspend fun import(source: String): BackupSummary {
            slow.await()
            imported += source
            return BackupSummary(likes = 2, playlists = 1)
        }
    }

    private object NoWork : AnalysisScheduler, AutoBackupControl {
        override val lastRunFailed = flowOf(false)
        override fun schedulePeriodic() = Unit
        override fun runNow(retryFailed: Boolean) = Unit
        override fun runNow() = Unit
        override fun schedule(enabled: Boolean) = Unit
    }

    private val viewModel by lazy { YourDataViewModel(recommender, FakeSettingsRepository(), NoWork, searches, backup, NoWork) }

    @Test
    fun `leaving the screen does not cut an import short`() {
        viewModel.importBackup("content://copia")
        viewModel.viewModelScope.cancel()
        slow.complete(Unit)

        assertEquals(listOf("content://copia"), imported)
    }

    @Test
    fun `forgetting everything deletes the searches at once and ends even after leaving the screen`() = runTest {
        searches.addSearch("joji")
        viewModel.forgetMe()
        assertTrue("no esperan a que se rehagan las recomendaciones", searches.recentSearches.first().isEmpty())

        viewModel.viewModelScope.cancel()
        slow.complete(Unit)
        assertEquals(listOf("forget"), recommender.calls)
    }
}
