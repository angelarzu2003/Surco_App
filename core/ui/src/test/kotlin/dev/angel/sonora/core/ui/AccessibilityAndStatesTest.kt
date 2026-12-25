package dev.angel.sonora.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SkeletonTrackList
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.component.contrast
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Lo que TalkBack recibe de los componentes y los estados de carga e interacción. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es")
class AccessibilityAndStatesTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a track row says it is playing and offers more options as its own action`() {
        var more = 0
        compose.setContent {
            SonoraTheme {
                TrackRow(track = testTrack(1, title = "Aftermath"), onClick = {}, onMoreClick = { more++ }, isCurrent = true)
            }
        }
        val row = compose.onNodeWithText("Aftermath", useUnmergedTree = false)
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Sonando ahora"))
        val actions = row.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Más opciones"), actions.map { it.label })
        actions.single().action()
        assertEquals(1, more)
    }

    @Test
    fun `the letters of the main button can be read in every theme, with and without glass`() {
        var settings by mutableStateOf(AppSettings())
        var glass by mutableStateOf(true)
        var contrast = 0f
        compose.setContent {
            SonoraTheme(settings) {
                val backdrop = rememberLayerBackdrop()
                CompositionLocalProvider(LocalBackdrop provides backdrop.takeIf { glass }) {
                    val shown = GlassDefaults.tinted(MaterialTheme.colorScheme.primary)
                    PrimaryButton(onClick = {}) { contrast = contrast(LocalContentColor.current, shown) }
                }
            }
        }

        for (mode in ThemeMode.entries) {
            for (withGlass in listOf(true, false)) {
                settings = AppSettings(themeMode = mode)
                glass = withGlass
                compose.waitForIdle()
                assertTrue("$mode, vidrio $withGlass: $contrast", contrast >= READABLE)
            }
        }
    }

    @Test
    fun `the skeleton is announced once as loading`() {
        compose.setContent { SonoraTheme { SkeletonTrackList(rows = 3) } }
        compose.mainClock.advanceTimeBy(DELAY_MS)
        compose.onNodeWithContentDescription("Cargando").assertExists()
    }

    @Test
    fun `glass buttons have a 48 dp touch target and a disabled state`() {
        var clicks = 0
        compose.setContent {
            SonoraTheme {
                Column {
                    LiquidIconButton(Icons.Rounded.Search, "Buscar", onClick = { clicks++ })
                    PrimaryButton(onClick = { clicks++ }, enabled = false) { Text("Reproducir") }
                }
            }
        }
        val search = compose.onNodeWithContentDescription("Buscar")
        search.assertHasClickAction().performClick()
        val bounds = search.fetchSemanticsNode().touchBoundsInRoot
        assertEquals(true, bounds.width >= with(compose.density) { 48.dp.toPx() } - 1)
        compose.onNodeWithText("Reproducir").assertIsNotEnabled()
        assertEquals(1, clicks)
    }

    private companion object {
        const val DELAY_MS = 500L

        /** Lo que pide WCAG para los controles. El rosa de la marca con letra blanca, sin vidrio, da 3.15; antes había 2.15. */
        const val READABLE = 3f
    }
}
