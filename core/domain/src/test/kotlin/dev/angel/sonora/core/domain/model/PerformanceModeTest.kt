package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceModeTest {

    @Test
    fun `automatic follows the phone`() {
        assertTrue(PerformanceMode.AUTO.ecoActive(lowEndDevice = true))
        assertFalse(PerformanceMode.AUTO.ecoActive(lowEndDevice = false))
    }

    @Test
    fun `the user can force it either way`() {
        assertTrue(PerformanceMode.ECO.ecoActive(lowEndDevice = false))
        assertFalse(PerformanceMode.FULL.ecoActive(lowEndDevice = true))
    }

    @Test
    fun `automatic is the default`() {
        assertTrue(AppSettings().performanceMode == PerformanceMode.AUTO)
    }
}
