package dev.angel.sonora.engine.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackControllersTest {

    private fun allows(
        isSelf: Boolean = false,
        isTrusted: Boolean = false,
        isSystem: Boolean = false,
        packageName: String = "com.otra.app",
    ) = PlaybackControllers.allows(isSelf, isTrusted, isSystem, packageName)

    @Test
    fun `the system controls keep working`() {
        assertTrue("la propia app (su notificación, el widget y los mosaicos)", allows(isSelf = true))
        assertTrue("con permiso de control o lector de notificaciones (relojes)", allows(isTrusted = true))
        assertTrue("widgets y pantalla de bloqueo de la marca", allows(isSystem = true, packageName = "com.vivo.musicwidgetmix"))
        assertTrue("por la sesión de Android (Bluetooth, botones)", allows(packageName = PlaybackControllers.PLATFORM_CONTROLLER))
    }

    @Test
    fun `android auto and the assistants can connect even when not preinstalled`() {
        assertTrue(allows(packageName = "com.google.android.projection.gearhead"))
        assertTrue(allows(packageName = "com.google.android.carassistant"))
        assertTrue("la app de Google instalada aparte", allows(packageName = "com.google.android.googlequicksearchbox"))
    }

    @Test
    fun `an ordinary app cannot connect by itself`() {
        assertFalse(allows())
        assertFalse("parecerse no basta", allows(packageName = "com.google.android.googlequicksearchbox.falso"))
    }

    @Test
    fun `only android auto browses the library, not every trusted controller`() {
        assertTrue("com.google.android.projection.gearhead" in PlaybackControllers.TRUSTED_BROWSERS)
        assertFalse("com.google.android.googlequicksearchbox" in PlaybackControllers.TRUSTED_BROWSERS)
    }
}
