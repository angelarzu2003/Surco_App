package dev.angel.sonora.ui

import androidx.compose.ui.geometry.Rect
import dev.angel.sonora.core.ui.tour.TourSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TourStopTest {

    @Test
    fun `it visits the ai, the names and the videos`() {
        val spots = listOf(TourSpot.RECOMMENDATIONS, TourSpot.CLEAN_NAMES, TourSpot.RESTORE_NAMES, TourSpot.VIDEOS)

        assertEquals(spots, TourStop.entries.map { it.spot })
    }

    @Test
    fun `the card goes below when it fits`() {
        assertEquals(CardSpot(220f, CardSpot.Arrow.UP), spot(Rect(0f, 100f, 50f, 200f)))
    }

    @Test
    fun `near the bottom the card goes above`() {
        assertEquals(CardSpot(480f, CardSpot.Arrow.DOWN), spot(Rect(0f, 800f, 50f, 850f)))
    }

    @Test
    fun `next to something tall it stays at the bottom without an arrow`() {
        val card = spot(Rect(0f, 200f, 50f, 800f))

        assertEquals(650f, card.top, 0f)
        assertNull(card.arrow)
    }

    private fun spot(hole: Rect) = cardSpot(hole, cardHeight = 300f, gap = 20f, safeTop = 50f, safeBottom = 950f)
}
