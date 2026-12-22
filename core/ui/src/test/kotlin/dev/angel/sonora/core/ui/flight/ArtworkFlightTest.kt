package dev.angel.sonora.core.ui.flight

import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkFlightTest {

    private var sheet = 0f
    private val card = FlightSpot(Rect(40f, 200f, 440f, 600f), 50f)
    private val pill = FlightSpot(Rect(60f, 2000f, 180f, 2120f), 60f)
    private val full = FlightSpot(Rect(40f, 300f, 1040f, 1300f), 80f)
    private val flight = ArtworkFlight { sheet }.apply {
        hero = card
        mini = pill
        player = full
    }

    @Test
    fun `at rest nobody flies and only the place that has it draws it`() = runTest {
        flight.heroOnScreen = true
        flight.dockTo(toHero = true, animate = false)
        assertFalse(flight.flying)
        assertEquals(1f, flight.heroAlpha)
        assertEquals(0f, flight.miniAlpha)
        assertTrue(flight.miniHidden)

        flight.heroOnScreen = false
        flight.dockTo(toHero = false, animate = false)
        assertFalse(flight.flying)
        assertEquals(0f, flight.heroAlpha)
        assertEquals(1f, flight.miniAlpha)
        assertFalse(flight.miniHidden)
    }

    @Test
    fun `opening the player goes from the pill to the big artwork`() {
        sheet = 0.5f
        assertTrue(flight.flying)
        assertEquals(0f, flight.miniAlpha)
        assertEquals(0f, flight.playerAlpha)
        assertEquals(Rect(50f, 1150f, 610f, 1710f), flight.spot()?.bounds)

        sheet = 1f
        assertFalse(flight.flying)
        assertEquals(1f, flight.playerAlpha)
    }

    @Test
    fun `it can open straight from the card`() = runTest {
        flight.dockTo(toHero = true, animate = false)
        sheet = 0.001f
        assertTrue(flight.flying)
        assertEquals(card.bounds.top, flight.spot()!!.bounds.top, 1f)
    }

    @Test
    fun `it lands on the shrunken artwork while paused`() {
        flight.playerScale = { 0.5f }
        sheet = 1f
        assertEquals(Rect(290f, 550f, 790f, 1050f), flight.spot()?.bounds)
    }

    @Test
    fun `without the big artwork or in eco mode everyone draws their own`() {
        sheet = 0.5f
        flight.player = null
        assertFalse(flight.flying)
        assertEquals(1f, flight.miniAlpha)

        flight.player = full
        flight.enabled = false
        assertFalse(flight.flying)
        assertEquals(1f, flight.miniAlpha)
        assertEquals(1f, flight.playerAlpha)
    }
}
