package dev.angel.sonora.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.repository.LinkImportState
import dev.angel.sonora.core.testing.FakePlaylistLinkImporter
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** La hoja se rehace al girar el teléfono y cuando Android cerró la app: el enlace compartido se importa una sola vez. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "es")
class LinkImportSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private val screen by lazy { StateRestorationTester(compose) }
    private var importer = FakePlaylistLinkImporter()
    private var viewModel = LinkImportViewModel(importer)
    private var open by mutableStateOf(true)

    private fun show() {
        screen.setContent {
            if (open) {
                SonoraTheme {
                    LinkImportSheet(LINK, onDismiss = { open = false }, onOpenPlaylist = {}, viewModel = viewModel)
                }
            }
        }
        compose.waitForIdle()
    }

    /** Android cerró la app y se vuelve a ella: la hoja recuerda su enlace, pero el importador ya no sabe nada. */
    private fun comeBackAfterBeingClosed() {
        importer = FakePlaylistLinkImporter()
        viewModel = LinkImportViewModel(importer)
        screen.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
    }

    private fun done() = LinkImportState.Done(PlaylistId(1), "Viaje", matched = 3, total = 3, tracks = emptyList())

    @Test
    fun `turning the phone keeps the result and does not import the list again`() {
        show()
        importer.state.value = done()
        compose.waitForIdle()

        screen.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Abrir lista").assertExists()
        assertEquals(listOf(LINK), importer.started)
    }

    @Test
    fun `a list left halfway says the rest will come`() {
        show()
        importer.state.value = done()
        compose.waitForIdle()
        val promise = "Las canciones que faltan se agregan solas"
        compose.onNodeWithText(promise, substring = true).assertDoesNotExist()

        importer.state.value = done().copy(matched = 2, moreLater = true)
        compose.waitForIdle()
        compose.onNodeWithText(promise, substring = true).assertExists()
    }

    @Test
    fun `coming back after Android closed the app does not import it again, and the sheet goes away`() {
        show()
        importer.state.value = done()
        compose.waitForIdle()

        comeBackAfterBeingClosed()

        assertEquals(emptyList<String>(), importer.started)
        assertTrue("la hoja vacía estorba", !open)
    }

    @Test
    fun `if it was cut halfway the link is still there to import it with a tap`() {
        show()
        importer.state.value = LinkImportState.Matching(done = 2, total = 3)
        compose.waitForIdle()

        comeBackAfterBeingClosed()

        assertEquals(emptyList<String>(), importer.started)
        compose.onNodeWithText(LINK).assertExists()
        compose.onNodeWithText("Importar").assertExists()
    }

    @Test
    fun `a list shared while another one is being imported is asked for too`() {
        importer.state.value = LinkImportState.Matching(done = 2, total = 3)

        show()

        assertEquals(listOf(LINK), importer.started)
    }

    private companion object {
        const val LINK = "https://music.youtube.com/playlist?list=PL123"
    }
}
