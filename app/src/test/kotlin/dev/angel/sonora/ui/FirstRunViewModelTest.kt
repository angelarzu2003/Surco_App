package dev.angel.sonora.ui

import dev.angel.sonora.core.domain.repository.BackupPreview
import dev.angel.sonora.core.domain.repository.BackupSummary
import dev.angel.sonora.core.domain.repository.LibraryBackup
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeLibraryScanner
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FirstRunViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val settings = FakeSettingsRepository()
    private val library = FakeLibraryRepository()
    private val playlists = FakePlaylistRepository()
    private val scanner = FakeLibraryScanner()
    private val backup = FakeBackup()

    private class FakeBackup : LibraryBackup {
        var preview = BackupPreview(likes = 2, playlists = 1, phoneSongs = 0)
        var valid = true
        val imported = mutableListOf<String>()
        override val canSaveToDevice = true
        override suspend fun export(destination: String) = BackupSummary(0, 0)
        override suspend fun saveToDevice() = BackupSummary(0, 0)
        override suspend fun inspect(source: String): BackupPreview = if (valid) preview else throw IOException("no es copia")
        override suspend fun import(source: String): BackupSummary {
            imported += source
            return BackupSummary(preview.likes, preview.playlists)
        }
    }

    private fun viewModel() = FirstRunViewModel(settings, library, playlists, scanner, backup)

    /** Ya se contestó lo del permiso: la pantalla queda en la oferta del respaldo. */
    private suspend fun atOffer(): FirstRunViewModel {
        settings.setPhoneAccessAsked()
        return viewModel()
    }

    @Test
    fun `the first launch asks for music access, then offers the backup`() = runTest {
        val model = viewModel()
        assertEquals(FirstRunStep.AskAccess, model.step.value)

        model.onAccessAnswered()

        assertTrue(settings.current.value.phoneAccessAsked)
        assertEquals("lee la música recién autorizada", 1, scanner.scans)
        assertEquals(FirstRunStep.Offer, model.step.value)
    }

    @Test
    fun `whoever already gave access is not asked again`() = runTest {
        scanner.phoneAccess.value = true
        assertEquals(FirstRunStep.Offer, viewModel().step.value)
    }

    @Test
    fun `saying no to access is not asked again on the next launch`() = runTest {
        viewModel().onAccessAnswered()
        assertEquals(FirstRunStep.Offer, viewModel().step.value)
    }

    @Test
    fun `the backup is offered only once`() = runTest {
        val first = atOffer()
        assertEquals(FirstRunStep.Offer, first.step.value)
        first.skipRestore()
        assertEquals(FirstRunStep.Hidden, first.step.value)
        assertEquals("no se vuelve a preguntar", FirstRunStep.Hidden, viewModel().step.value)
    }

    @Test
    fun `whoever already has playlists is not offered a backup and never will be`() = runTest {
        playlists.create("mi lista")
        assertEquals(FirstRunStep.Hidden, atOffer().step.value)
        assertTrue(settings.current.value.restoreOffered)
    }

    @Test
    fun `a backup with only online songs restores right away`() = runTest {
        val model = atOffer()
        model.onFilePicked("content://respaldo")
        assertEquals(listOf("content://respaldo"), backup.imported)
        assertEquals(FirstRunStep.Hidden, model.step.value)
        assertEquals(RestoreResult.Done(BackupSummary(2, 1)), model.result.value)
        assertTrue(settings.current.value.restoreOffered)
    }

    @Test
    fun `phone songs without access ask for it first so they are not lost`() = runTest {
        backup.preview = BackupPreview(likes = 1, playlists = 1, phoneSongs = 3)
        val model = atOffer()
        model.onFilePicked("content://respaldo")
        assertEquals(FirstRunStep.NeedsAccess("content://respaldo", 3), model.step.value)
        assertTrue("todavía no se importa", backup.imported.isEmpty())

        val scansBefore = scanner.scans
        model.onRestoreAccessAnswered("content://respaldo")
        assertEquals("lee la música antes de importar", scansBefore + 1, scanner.scans)
        assertEquals(listOf("content://respaldo"), backup.imported)
    }

    @Test
    fun `phone songs with access restore after reading the music`() = runTest {
        backup.preview = BackupPreview(likes = 0, playlists = 1, phoneSongs = 3)
        scanner.phoneAccess.value = true
        val model = viewModel()
        val scansBefore = scanner.scans
        model.onFilePicked("content://respaldo")
        assertEquals(scansBefore + 1, scanner.scans)
        assertEquals(listOf("content://respaldo"), backup.imported)
    }

    @Test
    fun `access can be refused and online songs still come back`() = runTest {
        backup.preview = BackupPreview(likes = 1, playlists = 1, phoneSongs = 3)
        val model = atOffer()
        model.onFilePicked("content://respaldo")
        model.restoreWithoutAccess("content://respaldo")
        assertEquals(listOf("content://respaldo"), backup.imported)
    }

    @Test
    fun `a wrong file says so and the offer stays open`() = runTest {
        backup.valid = false
        val model = atOffer()
        model.onFilePicked("content://otra-cosa")
        assertEquals(RestoreResult.Failed, model.result.value)
        assertEquals(FirstRunStep.Offer, model.step.value)
        assertFalse(settings.current.value.restoreOffered)
    }

    @Test
    fun `cancelling the picker keeps the question`() = runTest {
        val model = atOffer()
        model.onFilePicked(null)
        assertEquals(FirstRunStep.Offer, model.step.value)
        assertFalse(settings.current.value.restoreOffered)
    }
}
