package dev.angel.sonora.feature.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.LyricLine
import dev.angel.sonora.core.domain.model.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es")
class LyricsSyncTest {

    @get:Rule
    val compose = createComposeRule()

    private val synced = Lyrics(listOf(LyricLine(1_000, "Uno"), LyricLine(5_000, "Dos")), plain = null)
    private val position = mutableLongStateOf(4_000L)
    private var offset by mutableLongStateOf(0L)
    private var sought = -1L

    private fun show(lyrics: Lyrics) = compose.setContent {
        LyricsView(
            state = LyricsUiState.Ready(lyrics),
            position = position,
            onSeek = { sought = it },
            onClose = {},
            sync = LyricsSync(offset, onShift = { offset += it }, onReset = { offset = 0L }),
        )
    }

    @Test
    fun `lyrics that are late can be brought forward, and tapping a line still lands on it`() {
        show(synced)
        compose.onNodeWithText("¿No va a tiempo?").performClick()
        compose.onNodeWithText("Sin ajuste").assertIsDisplayed()
        repeat(3) { compose.onNodeWithContentDescription("Adelantar la letra").performClick() }
        compose.onNodeWithText("1,5 s antes").assertIsDisplayed()
        assertEquals(1_500L, offset)

        // "Dos" sale ahora en el segundo 3,5: tocarla lleva ahí y no al 5.
        compose.onNodeWithText("Dos").performClick()
        assertEquals(3_500L, sought)

        compose.onNodeWithText("1,5 s antes").performClick()
        assertEquals("tocar el ajuste lo quita", 0L, offset)
        compose.onNodeWithContentDescription("Listo").performClick()
        compose.onNodeWithText("¿No va a tiempo?").assertIsDisplayed()
    }

    @Test
    fun `lyrics without times have nothing to adjust`() {
        show(Lyrics(emptyList(), plain = "Uno\nDos"))
        compose.onNodeWithText("¿No va a tiempo?").assertDoesNotExist()
    }
}
