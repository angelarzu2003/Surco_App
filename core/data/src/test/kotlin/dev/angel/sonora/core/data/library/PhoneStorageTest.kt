package dev.angel.sonora.core.data.library

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun `without storage nothing is known`() = runTest {
        assertNull(PhoneStorage.whenReady(isReady = { false }, tries = 2) { listOf("canción") })
    }
}
