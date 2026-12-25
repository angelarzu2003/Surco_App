package dev.angel.sonora.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.repository.ExportImportError
import dev.angel.sonora.core.domain.repository.ExportImportState
import dev.angel.sonora.core.domain.repository.ExportService
import dev.angel.sonora.core.domain.repository.PlaylistChoice
import dev.angel.sonora.core.domain.repository.ServiceExportImporter
import dev.angel.sonora.core.domain.repository.SongPreview
import dev.angel.sonora.core.ui.theme.SonoraTheme
import dev.angel.sonora.feature.settings.ServiceImportSheet
import dev.angel.sonora.feature.settings.ServiceImportViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "Importar de otra app": los pasos de cada una, elegir qué traer, cómo va y abrir lo importado. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "es")
class ServiceImportSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private class FakeImporter : ServiceExportImporter {
        override val state = MutableStateFlow<ExportImportState>(ExportImportState.Idle)
        val calls = mutableListOf<String>()
        override fun start(uri: String) {
            calls += "start $uri"
        }
        override suspend fun preview(index: Int) = listOf(SongPreview("Marea alta", "Faros"))
        override fun confirm(playlists: Set<Int>, liked: Boolean, history: Boolean) {
            calls += "confirm $playlists $liked $history"
        }
        override fun reset() {
            calls += "reset"
        }
        override fun cancel() {
            calls += "cancel"
        }
    }

    private val importer = FakeImporter()
    private val viewModel = ServiceImportViewModel(importer)
    private val opened = mutableListOf<String>()
    private val screen by lazy { StateRestorationTester(compose) }
    private var shown by mutableStateOf(true)
    private val pages = object : UriHandler {
        override fun openUri(uri: String) {
            opened += uri
        }
    }

    private fun show(file: String? = null) {
        screen.setContent {
            SonoraTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalUriHandler provides pages) {
                    if (shown) {
                        ServiceImportSheet(file, { shown = false }, onOpenPlaylist = { opened += "lista ${it.value}" }, viewModel)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun becomes(state: ExportImportState) {
        importer.state.value = state
        compose.waitForIdle()
    }

    @Test
    fun `pandora says how to get the file and opens its page`() {
        show()
        compose.onNodeWithText("Tune My Music", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Pandora").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("entra con tu cuenta de Pandora", substring = true).assertExists()
        compose.onNodeWithText("Abrir la página").performScrollTo().performClick()
        assertEquals(listOf("https://www.tunemymusic.com/transfer/pandora-to-file"), opened)
    }

    @Test
    fun `the lists of the file are chosen, and cancelling the search stops it`() {
        show()
        val lists = listOf(PlaylistChoice(0, "Para correr", 12, true), PlaylistChoice(1, "Viaje", 3, true))
        becomes(ExportImportState.Choosing(ExportService.OTHER, lists, liked = 5))
        compose.onNodeWithText("Lo que trae tu archivo").assertExists()
        compose.onNodeWithText("Viaje").performClick()
        compose.onNodeWithText("Importar (2)").performClick()
        assertEquals("confirm [0] true false", importer.calls.last())

        becomes(ExportImportState.Matching(ExportService.OTHER, 4, 17))
        compose.onNodeWithText("Buscando canciones: 4 de 17").assertExists()
        compose.onNodeWithText("Cancelar").performClick()
        assertEquals("cancel", importer.calls.last())
        assertTrue(shown)
    }

    @Test
    fun `when it ends it says what came and opens the only list`() {
        show()
        becomes(ExportImportState.Done(ExportService.OTHER, 1, songs = 15, total = 17, liked = 0, playlistId = PlaylistId(7)))
        compose.onNodeWithText("15 de 17 canciones encontradas · 1 lista creada").assertExists()
        compose.onNodeWithText("Abrir lista").performClick()
        assertEquals(listOf("lista 7"), opened)
        assertTrue(!shown)
    }

    @Test
    fun `a wrong file explains which ones work and lets you pick another`() {
        show()
        becomes(ExportImportState.Failed(ExportImportError.NOT_AN_EXPORT))
        compose.onNodeWithText("Ese archivo no trae listas de canciones", substring = true).assertExists()
        compose.onNodeWithText("Elegir archivo").assertExists()
    }

    @Test
    fun `a file picked in the library starts once, also after turning the phone`() {
        show("content://x/lista.csv")
        screen.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals(listOf("start content://x/lista.csv"), importer.calls)
    }
}
