package dev.angel.sonora.ui

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "es-w360dp-h800dp-xxhdpi")
class TrackMenuSheetTest {

    @get:Rule
    val compose = createComposeRule()

    /** Los cuatro botones con sus textos más largos, en un teléfono angosto. */
    @Test
    fun `the quick actions of a liked and downloaded song can be read whole and are equally tall`() {
        val song = testTrack(1, liked = true).copy(source = TrackSource.YOUTUBE, uri = "youtube:abc")
        compose.setContent {
            SonoraTheme {
                TrackMenuSheet(
                    track = song,
                    extraActions = emptyList(),
                    onDismiss = {},
                    onPlayNext = {},
                    onAddToQueue = {},
                    onSaveToPlaylist = {},
                    onToggleLike = {},
                    onGoToAlbum = null,
                    onGoToArtist = null,
                    download = Download(song, DownloadState.DONE, downloadedBytes = 1, totalBytes = 1, provider = null, createdAtMs = 0),
                    onDownload = {},
                    onRemoveDownload = {},
                    onQualityOptions = {},
                    onStartRadio = {},
                )
            }
        }

        val labels = listOf("Reproducir siguiente", "Quitar Me gusta", "Guardar", "Borrar descarga")
        labels.forEach { assertFalse("se corta: $it", isCut(it)) }
        assertEquals("todos igual de altos", 1, labels.map { compose.onNodeWithText(it).getUnclippedBoundsInRoot().height }.distinct().size)
    }

    private fun isCut(text: String): Boolean {
        val layout = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layout)
        val shown = layout.single()
        return (0 until shown.lineCount).any(shown::isLineEllipsized)
    }
}
