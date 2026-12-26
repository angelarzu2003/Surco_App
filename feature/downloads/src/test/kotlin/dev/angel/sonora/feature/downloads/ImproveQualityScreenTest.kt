package dev.angel.sonora.feature.downloads

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.ImprovableSong
import dev.angel.sonora.core.domain.streaming.QualityReview
import dev.angel.sonora.core.domain.streaming.ReviewStatus
import dev.angel.sonora.core.domain.streaming.VersionDownload
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-w411dp-h891dp")
class ImproveQualityScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = ImproveQualityActions(
        analyze = { again -> calls += if (again) "otra vez" else "analizar" },
        pause = { calls += "pausar" },
        toggle = { calls += "palomear ${it.value}" },
        toggleAll = { calls += "todas" },
        limitTo = { calls += "hasta $it" },
        pick = { id, level -> calls += "${id.value} en $level" },
        download = { calls += "descargar" },
        removeDownloads = { calls += "borrar ${it.size}" },
    )

    @Test
    fun `it tells how the music is and starts the search`() {
        show(state(reviewed = 0))

        shown("Tu música: 12 canciones", "Sin pérdida", "Baja", "Busca una versión mejor de cada canción")
        compose.onNodeWithText("Analizar mi música").performClick()

        assertEquals(listOf("analizar"), calls)
    }

    @Test
    fun `while it searches it says which song, how many are left and what was found`() {
        show(state(reviewed = 3, ReviewStatus.RUNNING, song(1, OPUS)))

        shown("Buscando «Canción 7»", "Artista", "30 %", "3 de 10", "Ya hay 1 canción con mejor versión")
        compose.onNodeWithText("Pausar").performClick()
        compose.onNodeWithText("Ver la canción").performClick()

        assertEquals(listOf("pausar"), calls)
        compose.onNodeWithText("Elegir (1)").assertIsSelected()
    }

    @Test
    fun `when it finished it opens where the songs are chosen`() {
        show(state(reviewed = 10, ReviewStatus.STOPPED, song(1, HI_RES, OPUS), song(2, OPUS)))

        compose.onNodeWithText("Elegir (2)").assertIsSelected()
        compose.onNodeWithContentDescription("de MP3 128 a FLAC 24/96").assertExists()
        compose.onNodeWithContentDescription("de MP3 128 a Opus 160").assertExists()
        compose.onAllNodesWithText("Opus suena mejor que AAC", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Canción 1").performClick()
        compose.onNodeWithText("Todas").assertIsOn().performClick()
        compose.onNodeWithText("Descargar 2 · 94 MB").performClick()

        assertEquals(listOf("palomear 1", "todas", "descargar"), calls)
    }

    @Test
    fun `the quality is chosen for all of them or for one`() {
        show(state(reviewed = 10, ReviewStatus.STOPPED, song(1, HI_RES, OPUS)))

        compose.onNodeWithText("Calidad: la más alta").performClick()
        compose.onAllNodesWithText("Alta")[0].performClick()
        compose.onNodeWithText("Hi-Res").performClick()
        shown("FLAC 24/96 · 90 MB", "Opus 160 · 4 MB")
        compose.onNodeWithText("Opus 160 · 4 MB").performClick()

        assertEquals(listOf("hasta HIGH", "1 en HIGH"), calls)
    }

    @Test
    fun `a song on its way shows its progress and cannot be selected`() {
        val running = song(1, OPUS).copy(version = VersionDownload.Running(0.4f))
        val failed = song(2, OPUS).copy(version = VersionDownload.Failed)
        val state = state(reviewed = 10, ReviewStatus.STOPPED, running, failed)
        show(state.copy(choices = state.choices.map { it.copy(selected = false) }))

        shown("40 %")
        compose.onNodeWithText("Canción 1").assertIsNotEnabled()
        compose.onNodeWithText("Canción 2").assertIsOff()
        compose.onAllNodesWithText("Descargar", substring = true).assertCountEquals(0)
    }

    @Test
    fun `fewer kbps in a newer format are explained`() {
        val low = song(1, OPUS)
        show(state(reviewed = 10, ReviewStatus.STOPPED, low, song(2, OPUS).let { it.copy(track = it.track.copy(bitrateKbps = 192)) }))

        compose.onNodeWithText("Opus suena mejor que AAC", substring = true).assertIsDisplayed()
    }

    @Test
    fun `nothing better was found`() {
        show(state(reviewed = 10))

        shown("Por ahora no hay versiones mejores que las tuyas")
        compose.onNodeWithText("Otra vez").performClick()
        compose.onNodeWithText("Elegir").performClick()

        shown("Nada más por elegir")
        compose.onAllNodesWithText("Ir a Analizar").assertCountEquals(0)
        assertEquals(listOf("otra vez"), calls)
    }

    @Test
    fun `before searching, the second tab leads to the first one`() {
        show(state(reviewed = 0))
        compose.onNodeWithText("Elegir").performClick()
        shown("Todavía no hay canciones para elegir")

        compose.onNodeWithText("Ir a Analizar").performClick()

        compose.onNodeWithText("Analizar").assertIsSelected()
    }

    @Test
    fun `the previous files are deleted only after confirming`() {
        val download = testTrack(5).copy(source = TrackSource.YOUTUBE)
        show(state(reviewed = 10).copy(leftovers = listOf(download)))

        compose.onNodeWithText("Borrar los de antes").performScrollTo().performClick()
        assertEquals(emptyList<String>(), calls)
        shown("¿Borrar 1 archivo de antes?")
        compose.onNodeWithText("Borrar").performClick()

        assertEquals(listOf("borrar 1"), calls)
    }

    @Test
    fun `without internet by choice it offers to turn it on and does not search`() {
        show(state(reviewed = 0).copy(connection = Connection(downloadedOnly = true)))

        compose.onNodeWithText("Analizar mi música").assertIsNotEnabled()
    }

    @Test
    fun `without music it says so`() {
        show(ImproveQualityUiState(QualityReview(emptyMap(), total = 0, reviewed = 0, ReviewStatus.STOPPED)))

        shown("Todavía no hay canciones")
        compose.onAllNodesWithText("Analizar").assertCountEquals(0)
        compose.onAllNodes(isToggleable()).assertCountEquals(0)
    }

    private fun shown(vararg texts: String) = texts.forEach { compose.onNodeWithText(it).assertIsDisplayed() }

    private fun state(reviewed: Int, status: ReviewStatus = ReviewStatus.STOPPED, vararg songs: ImprovableSong) = ImproveQualityUiState(
        review = QualityReview(
            levels = mapOf(QualityLevel.LOSSLESS to 2, QualityLevel.LOW to 10),
            total = 10,
            reviewed = reviewed,
            status = status,
            current = testTrack(7).takeIf { status == ReviewStatus.RUNNING },
        ),
        choices = songs.map { SongChoice(it, it.best(), selected = it.available) },
    )

    private fun show(state: ImproveQualityUiState) = compose.setContent {
        SonoraTheme { ImproveQualityScreen(state, actions, onBack = {}) }
    }
}
