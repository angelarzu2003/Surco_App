package dev.angel.sonora.ui

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.testing.FakeSettingsRepository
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

    private val settings = FakeSettingsRepository()

    @Before
    fun clean() = prefs.edit(commit = true) { clear() }

    private fun viewModel() = WhatsNewViewModel(context, settings)

    /** Lo primero que se ve: sin las notas de la versión no hay mosaico. */
    private fun changesOr(phase: TourPhase) = if (BuildConfig.HAS_NOTES) TourPhase.CHANGES else phase

    @Test
    fun `a fresh install sees the changes and then the tour, once`() {
        val first = viewModel()
        assertEquals(changesOr(TourPhase.PAGES), first.phase.value)
        first.closeChanges()
        assertEquals("al cerrar los cambios sigue el recorrido", TourPhase.PAGES, first.phase.value)
        first.done()
        assertEquals(TourPhase.OFF, first.phase.value)

        assertEquals("la siguiente vez que se abre ya no sale", TourPhase.OFF, viewModel().phase.value)
    }

    @Test
    fun `who updates sees the changes but not the tour`() {
        // Ya contestó lo de la primera vez en la versión que tenía.
        settings.current.value = settings.current.value.copy(restoreOffered = true)
        val before = listOf("una versión sin recorrido" to null, "la 3.0.1" to "3.0-mosaico", "la versión de antes" to "3.0.0")
        before.forEach { (from, seen) ->
            prefs.edit(commit = true) { putString("vista", seen) }

            val updated = viewModel()
            assertEquals("desde $from", changesOr(TourPhase.OFF), updated.phase.value)
            updated.closeChanges()

            assertEquals("desde $from, al cerrar los cambios queda la app", TourPhase.OFF, updated.phase.value)
            assertEquals("la siguiente vez que se abre ya no sale", TourPhase.OFF, viewModel().phase.value)
        }
    }

    @Test
    fun `closing the app halfway does not repeat it`() {
        viewModel()

        assertEquals(TourPhase.OFF, viewModel().phase.value)
    }

    @Test
    fun `it can be seen again from settings`() {
        viewModel().done()
        val later = viewModel()

        later.open()

        assertEquals(TourPhase.PAGES, later.phase.value)
        assertFalse("se abre desde la primera página", later.backFromGuide)
    }

    @Test
    fun `going back from the guide reopens the last page`() {
        val tour = viewModel()
        tour.startGuide()
        assertEquals(TourPhase.GUIDE, tour.phase.value)

        tour.backToPages()

        assertEquals(TourPhase.PAGES, tour.phase.value)
        assertTrue(tour.backFromGuide)
    }
}
