package dev.angel.sonora.engine.playback

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class PlaybackButtonReceiverTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun lastQueue(ids: String) =
        context.getSharedPreferences(LastSession.PREFS, Context.MODE_PRIVATE).edit().putString(LastSession.KEY_IDS, ids).commit()

    @Test
    fun `without a queue to go back to the widget opens the app instead of a silent service`() {
        assertFalse(PlaybackButtonReceiver.playLast(context))
        assertNull(shadowOf(context).nextStartedService)
    }

    @Test
    fun `the widget starts the player where you were without opening the app`() {
        lastQueue("track:1#x")
        assertTrue(PlaybackButtonReceiver.playLast(context))
        assertEquals(PlaybackService::class.java.name, shadowOf(context).nextStartedService?.component?.className)
        assertNull(shadowOf(context).nextStartedActivity)
    }
}
