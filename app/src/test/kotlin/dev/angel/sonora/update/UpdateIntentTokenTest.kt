package dev.angel.sonora.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateIntentTokenTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `only the token of the real notification starts the update, and only once`() {
        val token = UpdateIntentToken.issue(context)
        assertFalse("otra app sin clave", UpdateIntentToken.consume(context, null))
        assertFalse("otra app con una clave inventada", UpdateIntentToken.consume(context, "inventada"))
        assertTrue(UpdateIntentToken.consume(context, token))
        assertFalse("ya se gastó", UpdateIntentToken.consume(context, token))
    }

    @Test
    fun `a new notification replaces the previous token`() {
        val old = UpdateIntentToken.issue(context)
        val current = UpdateIntentToken.issue(context)
        assertFalse(UpdateIntentToken.consume(context, old))
        assertTrue(UpdateIntentToken.consume(context, current))
    }
}
