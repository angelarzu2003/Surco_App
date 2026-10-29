package dev.angel.sonora.core.database.cipher

import org.junit.Assert.assertEquals
import org.junit.Test

class RawKeyTest {
    @Test
    fun `secret becomes a sqlcipher raw key literal with 64 hex digits`() {
        val secret = ByteArray(32) { (it * 8 - 128).toByte() }
        val key = RawKey.of(secret).toString(Charsets.US_ASCII)

        assertEquals(67, key.length)
        assertEquals("x'8088", key.take(6))
        assertEquals("'", key.takeLast(1))
        assertEquals(true, key.drop(2).dropLast(1).all { it in '0'..'9' || it in 'a'..'f' })
    }
}
