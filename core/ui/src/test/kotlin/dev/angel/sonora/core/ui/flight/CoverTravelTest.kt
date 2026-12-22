package dev.angel.sonora.core.ui.flight

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CoverTravelTest {

    @get:Rule
    val compose = createComposeRule()

    private val travel = CoverTravel()
    private var opened by mutableStateOf(false)
    private var headerKey = "album/1"

    /** Una lista con una portada chica y la pantalla que abre, con la grande. */
    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalCoverTravel provides travel) {
            Box(Modifier.fillMaxSize()) {
                AnimatedContent(opened, transitionSpec = { EnterTransition.None togetherWith ExitTransition.None }) { detail ->
                    val screen = transition
                    val shown = screen.animateFloat({ tween(DURATION) }, "shown") { if (it == EnterExitState.Visible) 1f else 0f }
                    val arrival = remember {
                        ScreenArrival(
                            { screen.currentState != EnterExitState.Visible && screen.targetState == EnterExitState.Visible },
                            { shown.value },
                        )
                    }
                    CompositionLocalProvider(LocalScreenArrival provides arrival) {
                        val shape = RoundedCornerShape(8.dp)
                        Box(Modifier.fillMaxSize()) {
                            if (detail) {
                                Box(
                                    Modifier
                                        .testTag(HEADER)
                                        .offset(50.dp, 20.dp)
                                        .size(200.dp)
                                        .travellingCover(headerKey, ART, shape, role = CoverRole.HEADER),
                                )
                            } else {
                                Box(Modifier.offset(10.dp, 300.dp).size(50.dp).travellingCover("album/1", ART, shape))
                            }
                        }
                    }
                }
                TravellingCover(travel)
            }
        }
    }

    private fun open(value: Boolean) {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            opened = value
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(DURATION / 2L)
    }

    private fun land() {
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun `the cover travels to the screen it opens and back`() {
        show()
        open(true)
        val going = checkNotNull(travel.trip)
        assertTrue(going.ready)
        assertTrue(going.progress() in 0.1f..0.9f)
        assertTrue(travel.hides(going.from) && travel.hides(going.to))
        assertEquals(200f, checkNotNull(travel.spot(going.to)).bounds.width / compose.density.density, 1f)
        land()
        assertNull(travel.trip)

        open(false)
        assertNotNull(travel.trip)
        assertTrue(checkNotNull(travel.trip).from.header)
        land()
        assertNull(travel.trip)
    }

    @Test
    fun `a screen with another cover does not receive it`() {
        headerKey = "album/2"
        show()
        open(true)
        compose.onNodeWithTag(HEADER).assertExists()
        assertNull(travel.trip)
    }

    private companion object {
        const val DURATION = 400
        const val HEADER = "header"
        val ART = listOf("content://portada")
    }
}
