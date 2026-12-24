package dev.angel.sonora.ui

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class WhatsNewViewModelTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = context.getSharedPreferences("novedades", Context.MODE_PRIVATE)

    /** Sin las notas de la versión no hay mosaico: se empieza por las páginas. */
    private val firstPhase = if (BuildConfig.HAS_NOTES) TourPhase.CHANGES else TourPhase.PAGES

    @Before
    fun clean() = prefs.edit(commit = true) { clear() }

    @Test
    fun `a fresh install sees the changes and then the tour, once`() {
        val first = WhatsNewViewModel(context)
        assertEquals(firstPhase, first.phase.value)
        first.open()
        assertEquals("al cerrar los cambios sigue el recorrido", TourPhase.PAGES, first.phase.value)
        first.done()
        assertEquals(TourPhase.OFF, first.phase.value)

        assertEquals("la siguiente vez que se abre ya no sale", TourPhase.OFF, WhatsNewViewModel(context).phase.value)
    }

    @Test
    fun `who already saw an older edition sees the new one`() {
        prefs.edit(commit = true) { putString("vista", "3.0-ajustes") }

        assertEquals(firstPhase, WhatsNewViewModel(context).phase.value)
    }

    @Test
    fun `closing the app halfway does not repeat it`() {
        WhatsNewViewModel(context)

        assertEquals(TourPhase.OFF, WhatsNewViewModel(context).phase.value)
    }

    @Test
    fun `it can be seen again from settings`() {
        WhatsNewViewModel(context).done()
        val later = WhatsNewViewModel(context)

        later.open()

        assertEquals(TourPhase.PAGES, later.phase.value)
        assertFalse("se abre desde la primera página", later.backFromGuide)
    }

    @Test
    fun `going back from the guide reopens the last page`() {
        val tour = WhatsNewViewModel(context)
        tour.startGuide()
        assertEquals(TourPhase.GUIDE, tour.phase.value)

        tour.backToPages()

        assertEquals(TourPhase.PAGES, tour.phase.value)
        assertTrue(tour.backFromGuide)
    }
}
