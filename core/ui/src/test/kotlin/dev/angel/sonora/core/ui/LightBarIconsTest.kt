package dev.angel.sonora.core.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.ui.glass.LightBarIcons
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Con el tema claro, la hora y la batería son oscuras: sobre una pantalla de fondo oscuro fijo no se veían. */
@RunWith(AndroidJUnit4::class)
class LightBarIconsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `over a dark screen they turn white, and go back to those of the theme when it closes`() {
        var covered by mutableStateOf(true)
        var buttonsToo by mutableStateOf(false)
        lateinit var bars: WindowInsetsControllerCompat
        compose.setContent {
            val window = checkNotNull(LocalActivity.current).window
            bars = remember(window) { WindowCompat.getInsetsController(window, window.decorView).also { it.likeTheLightTheme() } }
            SonoraTheme(AppSettings(themeMode = ThemeMode.LIGHT)) {
                if (covered) LightBarIcons(navigation = buttonsToo)
            }
        }
        compose.waitForIdle()
        assertFalse(bars.isAppearanceLightStatusBars)
        assertTrue("abajo sigue el fondo del tema", bars.isAppearanceLightNavigationBars)

        buttonsToo = true
        compose.waitForIdle()
        assertFalse(bars.isAppearanceLightStatusBars)
        assertFalse(bars.isAppearanceLightNavigationBars)

        covered = false
        compose.waitForIdle()
        assertTrue(bars.isAppearanceLightStatusBars)
        assertTrue(bars.isAppearanceLightNavigationBars)
    }

    private fun WindowInsetsControllerCompat.likeTheLightTheme() {
        isAppearanceLightStatusBars = true
        isAppearanceLightNavigationBars = true
    }
}
