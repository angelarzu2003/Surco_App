package dev.angel.sonora.ui

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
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

    @Before
    fun clean() = prefs.edit(commit = true) { clear() }

    @Test
    fun `a fresh install sees the tour once`() {
        val first = WhatsNewViewModel(context)
        assertTrue(first.show.value)
        first.done()
        assertFalse(first.show.value)

        assertFalse("la siguiente vez que se abre ya no sale", WhatsNewViewModel(context).show.value)
    }

    @Test
    fun `who already saw an older edition sees the new one`() {
        prefs.edit(commit = true) { putString("vista", "3.0") }

        assertTrue(WhatsNewViewModel(context).show.value)
    }

    @Test
    fun `closing the app halfway does not repeat it`() {
        WhatsNewViewModel(context)

        assertFalse(WhatsNewViewModel(context).show.value)
    }

    @Test
    fun `it can be seen again from settings`() {
        WhatsNewViewModel(context).done()
        val later = WhatsNewViewModel(context)

        later.open()

        assertTrue(later.show.value)
    }
}
