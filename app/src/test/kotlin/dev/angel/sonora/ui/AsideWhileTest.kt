package dev.angel.sonora.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AsideWhileTest {

    @get:Rule
    val compose = createComposeRule()

    private var floating by mutableStateOf(false)
    private var landscape by mutableStateOf(false)

    @Test
    fun `the app keeps its size and stays out of sight while the video floats`() {
        val sizes = mutableListOf<IntSize>()
        compose.setContent {
            val window = when {
                floating -> Modifier.size(90.dp, 50.dp)
                landscape -> Modifier.size(300.dp, 200.dp)
                else -> Modifier.size(200.dp, 300.dp)
            }
            Box(window) {
                Box(Modifier.asideWhile(floating).fillMaxSize().onSizeChanged { sizes += it }.testTag("app"))
            }
        }
        compose.onNodeWithTag("app").assertIsDisplayed()

        floating = true
        compose.onNodeWithTag("app").assertIsNotDisplayed()
        assertEquals("no se acomodó al tamaño de la ventana flotante", 1, sizes.size)

        floating = false
        compose.onNodeWithTag("app").assertIsDisplayed()
        assertEquals("al volver sigue igual", 1, sizes.size)

        landscape = true
        compose.waitForIdle()
        assertEquals("fuera de la ventana flotante cambia como siempre", 2, sizes.size)
    }
}
