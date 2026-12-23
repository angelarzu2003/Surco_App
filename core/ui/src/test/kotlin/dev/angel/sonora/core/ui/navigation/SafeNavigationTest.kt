package dev.angel.sonora.core.ui.navigation

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SafeNavigationTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val back by lazy { BackOnce(nav) }

    @Before
    fun setUp() {
        rule.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = "inicio") {
                composable("inicio") { Text("inicio") }
                composable("lista/{id}") { Text("lista") }
            }
        }
        rule.waitForIdle()
    }

    private fun here(): String? = rule.runOnIdle { nav.currentBackStackEntry?.destination?.route }
    private fun previous(): String? = rule.runOnIdle { nav.previousBackStackEntry?.destination?.route }

    @Test
    fun `two quick taps open one screen`() {
        rule.runOnIdle {
            nav.openScreen("lista/1")
            nav.openScreen("lista/1")
        }

        assertEquals("lista/{id}", here())
        assertEquals("inicio", previous())
    }

    @Test
    fun `another list opens on top of the first`() {
        rule.runOnIdle { nav.openScreen("lista/1") }
        rule.runOnIdle { nav.openScreen("lista/2") }

        assertEquals("lista/{id}", previous())
    }

    @Test
    fun `two quick backs leave only one screen`() {
        rule.runOnIdle { nav.openScreen("lista/1") }
        rule.runOnIdle { nav.openScreen("lista/2") }
        rule.runOnIdle {
            back()
            back()
        }

        assertEquals("lista/{id}", here())
        assertEquals("inicio", previous())
        // Cuando ya se fue, se puede seguir volviendo.
        rule.runOnIdle { back() }
        assertEquals("inicio", here())
    }

    @Test
    fun `the first screen never goes away`() {
        rule.runOnIdle { back() }

        assertEquals("inicio", here())
        assertNull(previous())
    }
}
