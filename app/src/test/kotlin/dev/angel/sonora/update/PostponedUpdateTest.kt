package dev.angel.sonora.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PostponedUpdateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var now = 1_000_000L
    private val postponed = PostponedUpdate(context) { now }

    @Test
    fun `later hides that version for twelve hours, even after reopening the app`() {
        postponed.postpone("2.0.5")
        assertTrue(PostponedUpdate(context) { now }.isPostponed("2.0.5"))
        now += PostponedUpdate.SNOOZE_MS - 1
        assertTrue(postponed.isPostponed("2.0.5"))
        now += 2
        assertFalse(postponed.isPostponed("2.0.5"))
    }

    @Test
    fun `a newer version than the postponed one is offered right away`() {
        postponed.postpone("2.0.5")
        assertFalse(postponed.isPostponed("2.0.6"))
    }
}
