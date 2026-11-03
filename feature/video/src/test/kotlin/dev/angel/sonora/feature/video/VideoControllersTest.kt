package dev.angel.sonora.feature.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoControllersTest {

    private fun allows(
        isSelf: Boolean = false,
        isTrusted: Boolean = false,
        isSystem: Boolean = false,
        packageName: String = "com.otra.app",
    ) = VideoControllers.allows(isSelf, isTrusted, isSystem, packageName)

    @Test
    fun `the system controls keep working`() {
        assertTrue("la propia app (su notificación)", allows(isSelf = true))
        assertTrue("con permiso de control o lector de notificaciones", allows(isTrusted = true))
        assertTrue("widgets y pantalla de bloqueo de la marca", allows(isSystem = true, packageName = "com.vivo.musicwidgetmix"))
        assertTrue("por la sesión de Android", allows(packageName = VideoControllers.PLATFORM_CONTROLLER))
    }

    @Test
    fun `an ordinary app cannot connect by itself`() {
        assertFalse(allows())
    }
}
