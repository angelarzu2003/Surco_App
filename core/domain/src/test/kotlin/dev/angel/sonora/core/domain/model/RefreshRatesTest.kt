package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshRatesTest {

    @Test
    fun `only the rates this screen has are offered`() {
        // El Vivo del dueño: 60, 90, 120 y 144 (con modos repetidos por resolución y 59.94).
        assertEquals(listOf(60, 90, 120, 144), RefreshRates.offered(listOf(144f, 59.94f, 60f, 120f, 90f, 120f)))
        assertEquals("un teléfono de 60 Hz solo tiene 60", listOf(60), RefreshRates.offered(listOf(60f)))
        assertEquals("y uno de 30 y 60, esas dos", listOf(30, 60), RefreshRates.offered(listOf(30f, 60f)))
        assertEquals("los modos de reposo de las LTPO no", listOf(60, 120), RefreshRates.offered(listOf(1f, 10f, 24f, 60f, 120f)))
    }

    @Test
    fun `the marked option is the one really applied`() {
        val vivo = listOf(60, 90, 120, 144)
        assertEquals(120, RefreshRates.shown(120, vivo))
        assertEquals("\"la máxima\" de antes es la más alta", 144, RefreshRates.shown(AppSettings.REFRESH_RATE_MAX, vivo))
        assertEquals("120 guardado en una pantalla de 60/90: la más cercana", 90, RefreshRates.shown(120, listOf(60, 90)))
        assertNull(RefreshRates.shown(120, emptyList()))
    }
}
