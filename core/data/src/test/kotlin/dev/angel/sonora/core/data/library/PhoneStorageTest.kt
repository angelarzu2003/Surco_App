package dev.angel.sonora.core.data.library

import android.os.Environment
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneStorageTest {

    @Test
    fun `it waits for the storage instead of reading an empty phone`() = runTest {
        var checks = 0
        var reads = 0
        val songs = PhoneStorage.whenReady(isReady = { ++checks >= 3 }) {
            reads++
            listOf("canción")
        }
        assertEquals(listOf("canción"), songs)
        assertEquals(1, reads)
    }

    @Test
    fun `a volume MediaStore does not know yet is tried again`() = runTest {
        var reads = 0
        val songs = PhoneStorage.whenReady(isReady = { true }) {
            require(++reads >= 2) { "Volume external_primary not found" }
            listOf("canción")
        }
        assertEquals(listOf("canción"), songs)
    }

    @Test
    fun `a memory card that is still mounting does not count as empty`() {
        val known = setOf("external_primary")
        assertTrue(PhoneStorage.Card("1a2b-3c4d", Environment.MEDIA_CHECKING).isPending(known))
        assertTrue(PhoneStorage.Card("1a2b-3c4d", Environment.MEDIA_UNMOUNTED).isPending(known))
        assertTrue("montada, pero MediaStore aún no la lee", PhoneStorage.Card("1a2b-3c4d", Environment.MEDIA_MOUNTED).isPending(known))
        assertFalse(PhoneStorage.Card("1a2b-3c4d", Environment.MEDIA_MOUNTED).isPending(known + "1a2b-3c4d"))
        assertFalse("se sacó", PhoneStorage.Card("1a2b-3c4d", Environment.MEDIA_REMOVED).isPending(known))
        assertFalse("Android 9 o menos", PhoneStorage.Card("1a2b-3c4d", Environment.MEDIA_MOUNTED).isPending(null))
    }

    @Test
    fun `without storage nothing is known`() = runTest {
        assertNull(PhoneStorage.whenReady(isReady = { false }, tries = 2) { listOf("canción") })
    }
}
