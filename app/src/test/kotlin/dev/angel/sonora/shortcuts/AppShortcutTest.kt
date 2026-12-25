package dev.angel.sonora.shortcuts

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.MainActivity
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakePlaybackController
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "es")
class AppShortcutTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `holding the icon offers the four shortcuts and each one opens this same app`() {
        AppShortcut.publish(context)
        val shown = ShortcutManagerCompat.getDynamicShortcuts(context).sortedBy { it.rank }
        assertEquals(listOf("Buscar", "Me gusta", "Aleatorio", "Seguir donde ibas"), shown.map { it.shortLabel.toString() })
        shown.forEach { shortcut ->
            assertEquals(MainActivity::class.java.name, shortcut.intent.component?.className)
            assertEquals("la experimental y la estable no se cruzan", context.packageName, shortcut.intent.component?.packageName)
            assertEquals(shortcut.id, AppShortcut.of(shortcut.intent)?.name)
        }
    }

    @Test
    fun `opening the app normally is not a shortcut`() {
        assertNull(AppShortcut.of(null))
        assertNull(AppShortcut.of(Intent(Intent.ACTION_MAIN)))
        assertNull(AppShortcut.of(Intent(Intent.ACTION_SEND)))
    }

    @Test
    fun `shuffle plays the whole library, and says so when it is empty`() = runTest {
        val library = FakeLibraryRepository()
        val controller = FakePlaybackController()
        val model = ShortcutViewModel(context, library, controller)
        assertFalse(model.shuffle())

        library.tracks.value = listOf(testTrack(1), testTrack(2))
        assertTrue(model.shuffle())
        assertEquals(listOf("play(2,0,true)"), controller.calls)
    }

    @Test
    fun `there is nothing to resume the first time`() {
        assertFalse(ShortcutViewModel(context, FakeLibraryRepository(), FakePlaybackController()).resume())
    }
}
