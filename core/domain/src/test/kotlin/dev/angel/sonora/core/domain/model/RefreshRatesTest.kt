package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshRatesTest {

    /** El Vivo del dueño: 60, 90, 120 y 144 (con modos repetidos por resolución y 59.94). */
    private val vivo = RefreshRates.offered(listOf(144f, 59.94f, 60f, 120f, 90f, 120f))

    @Test
    fun `only the rates this screen has count`() {
        assertEquals(listOf(60, 90, 120, 144), vivo)
        assertEquals("un teléfono de 60 Hz solo tiene 60", listOf(60), RefreshRates.offered(listOf(60f)))
        assertEquals("y uno de 30 y 60, esas dos", listOf(30, 60), RefreshRates.offered(listOf(30f, 60f)))
        assertEquals("los modos de reposo de las LTPO no", listOf(60, 120), RefreshRates.offered(listOf(1f, 10f, 24f, 60f, 120f)))
    }

    @Test
    fun `performance decides how fast the screen goes`() {
        fun rate(mode: PerformanceMode, offered: List<Int> = vivo) = RefreshRates.nearest(mode.refreshRateHz, offered)
        assertEquals("Modo Eco gasta menos", 60, rate(PerformanceMode.ECO))
        assertEquals("Automático, como hasta ahora", 120, rate(PerformanceMode.AUTO))
        assertEquals("Todos los efectos, la más alta", 144, rate(PerformanceMode.FULL))
        assertEquals("una pantalla de 60/90 no llega a 120", 90, rate(PerformanceMode.AUTO, listOf(60, 90)))
        assertNull(rate(PerformanceMode.AUTO, emptyList()))
    }
}
