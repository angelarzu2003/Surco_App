package dev.angel.sonora.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneBrandTest {

    @Test
    fun `each maker gets its own steps and sub brands go with their maker`() {
        assertEquals(PhoneBrand.VIVO, PhoneBrand.of("vivo"))
        assertEquals(PhoneBrand.VIVO, PhoneBrand.of("iQOO"))
        assertEquals(PhoneBrand.XIAOMI, PhoneBrand.of("Xiaomi"))
        assertEquals(PhoneBrand.XIAOMI, PhoneBrand.of("POCO"))
        assertEquals(PhoneBrand.SAMSUNG, PhoneBrand.of("samsung"))
        assertEquals(PhoneBrand.HUAWEI, PhoneBrand.of("HONOR"))
        assertEquals(PhoneBrand.OPPO, PhoneBrand.of("OnePlus"))
        assertEquals(PhoneBrand.OTHER, PhoneBrand.of("Google"))
    }
}
