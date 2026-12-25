package dev.angel.sonora.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.core.ui.component.FoundInList
import dev.angel.sonora.core.ui.component.SearchInListButton
import dev.angel.sonora.core.ui.component.SearchInListField
import dev.angel.sonora.core.ui.component.rememberSearchInList
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es")
class SearchInListTest {

    @get:Rule
    val compose = createComposeRule()

    private val tracks = listOf(testTrack(1, title = "Marea alta"), testTrack(2, title = "Luz de neón"), testTrack(3, title = "Neón"))

    @Test
    fun `finding a song plays the whole list from there`() {
        var played = -1
        compose.setContent {
            SonoraTheme {
                val search = rememberSearchInList()
                Column {
                    if (search.isOpen) SearchInListField(search) else SearchInListButton(search)
                    if (search.isSearching) {
                        FoundInList(tracks, search.query.orEmpty(), onPlay = { played = it }, onMore = {})
                    } else {
                        Text("la lista entera")
                    }
                }
            }
        }
        compose.onNodeWithText("la lista entera").assertIsDisplayed()
        compose.onNodeWithContentDescription("Buscar en esta lista").performClick()
        compose.onNodeWithText("la lista entera").assertIsDisplayed()

        compose.onNode(hasSetTextAction()).performTextInput("neon")
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText("Neón")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Marea alta").assertDoesNotExist()
        compose.onNodeWithText("Neón").performClick()
        assertEquals("su lugar en la lista completa", 2, played)

        compose.onNodeWithContentDescription("Borrar").performClick()
        compose.onNodeWithText("la lista entera").assertIsDisplayed()

        compose.onNode(hasSetTextAction()).performTextInput("zzz")
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodes(hasText("Nada en esta lista con «zzz»")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private companion object {
        const val WAIT_MS = 5_000L
    }
}
