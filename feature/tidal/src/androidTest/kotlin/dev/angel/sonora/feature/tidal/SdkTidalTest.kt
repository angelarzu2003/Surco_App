package dev.angel.sonora.feature.tidal

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.angel.sonora.core.domain.config.StreamingConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** El SDK se compiló contra un Media3 más viejo: aquí se comprueba, en un Android de verdad, que arranca con el de Surco. */
@RunWith(AndroidJUnit4::class)
class SdkTidalTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val application = instrumentation.targetContext.applicationContext as Application

    @Test
    fun withoutLoginNothingPlaysAndNothingCrashes() {
        val tidal = SdkTidal(application, StreamingConfig(tidalClientId = "prueba"))
        assertFalse(runBlocking { tidal.isLoggedIn() })
        assertTrue(tidal.loginUrl().startsWith("https://login.tidal.com/authorize"))
        instrumentation.runOnMainSync { tidal.play(TidalTrack("1566", "T", "A", 1_000, null), next = null) }
        // Sin sesión el SDK reintenta contra TIDAL: lo que importa es que no suene nada ni se cierre la app.
        Thread.sleep(WAIT_MS)
        assertEquals("1566", tidal.playback.value.trackId)
        assertFalse(tidal.playback.value.playing)
        instrumentation.runOnMainSync {
            tidal.toggle()
            tidal.stop()
        }
        assertEquals(TidalPlayback(), tidal.playback.value)
    }

    @Test
    fun withoutAClientIdTheSectionIsNotSetUp() {
        assertFalse(SdkTidal(application, StreamingConfig()).available)
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
