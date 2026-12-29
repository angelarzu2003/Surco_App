package dev.angel.sonora.core.ui

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.ui.glass.LightBarIcons
import dev.angel.sonora.core.ui.theme.SonoraTheme
import dev.angel.sonora.core.ui.theme.ThemedSystemBars
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Con el teléfono en claro y Surco en oscuro, al girar la hora y la batería se ponían negras sobre negro. */
@RunWith(AndroidJUnit4::class)
class ThemedSystemBarsTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val darkIcons: Boolean
        get() = compose.activity.window.let { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars }

    @Test
    fun `turning the phone keeps the icons of the theme of the app`() {
        val bars = ThemedSystemBars(compose.activity)
        bars.update()
        assertTrue("el teléfono está en claro", darkIcons)

        bars.update(dark = true)
        assertFalse(darkIcons)
        turn()
        assertFalse(darkIcons)

        bars.update(dark = false)
        turn()
        assertTrue(darkIcons)
    }

    @Test
    fun `over a dark screen they stay white after turning the phone`() {
        ThemedSystemBars(compose.activity).update(dark = false)
        compose.setContent { SonoraTheme(AppSettings(themeMode = ThemeMode.LIGHT)) { LightBarIcons() } }
        compose.waitForIdle()
        assertFalse(darkIcons)

        turn()
        compose.waitForIdle()
        assertFalse(darkIcons)
    }

    private fun turn() = compose.runOnUiThread {
        val now = Configuration(compose.activity.resources.configuration)
        val sideways = if (now.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            Configuration.ORIENTATION_PORTRAIT
        } else {
            Configuration.ORIENTATION_LANDSCAPE
        }
        compose.activity.window.decorView.dispatchConfigurationChanged(now.apply { orientation = sideways })
    }
}
