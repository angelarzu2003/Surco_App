package dev.angel.sonora.ui

import androidx.compose.ui.geometry.Rect
import dev.angel.sonora.core.ui.tour.TourSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TourStopTest {

    @Test
    fun `a new install only visits what it already has`() {
        assertEquals(listOf(TourStop.KEEP_CHARGING, TourStop.WHATS_NEW), stopsFor(atHome = emptySet(), hasSong = false))
    }

    @Test
    fun `with music it visits everything in order`() {
        val all = setOf(TourSpot.YEAR, TourSpot.QUICK_ACCESS, TourSpot.QUICK_DOWNLOAD)

        assertEquals(TourStop.entries.toList(), stopsFor(all, hasSong = true))
    }

    @Test
    fun `out of season the year is skipped`() {
        val stops = stopsFor(setOf(TourSpot.QUICK_ACCESS), hasSong = true)

        assertEquals(listOf(TourStop.QUICK_ACCESS, TourStop.LYRICS, TourStop.KEEP_CHARGING, TourStop.WHATS_NEW), stops)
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
