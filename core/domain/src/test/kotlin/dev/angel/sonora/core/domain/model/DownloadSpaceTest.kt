package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadSpaceTest {

    private val mb = DownloadStorage.BYTES_PER_MB
    private val reserve = 500 * mb

    @Test
    fun `without a limit only the free space reserve matters`() {
        val storage =
            DownloadStorage(
                usedBytes = 50_000 * mb,
                limitBytes = DownloadStorage.limitOf(0),
                freeBytes = 2_000 * mb,
                reserveBytes = reserve,
            )
        assertNull(storage.problemFor(80 * mb))
        assertEquals(DownloadSpaceProblem.LOW_SPACE, storage.problemFor(1_600 * mb))
        assertFalse(storage.lowSpace)
    }

    @Test
    fun `the limit stops a song that does not fit, even with plenty of free space`() {
        val storage =
            DownloadStorage(
                usedBytes = 1_000 * mb,
                limitBytes = DownloadStorage.limitOf(1024),
                freeBytes = 50_000 * mb,
                reserveBytes = reserve,
            )
        assertNull(storage.problemFor(20 * mb))
        assertEquals(DownloadSpaceProblem.LIMIT_REACHED, storage.problemFor(30 * mb))
    }

    @Test
    fun `unknown sizes are checked against what is already used and the warning shows near the reserve`() {
        val full = DownloadStorage(usedBytes = 1024 * mb, limitBytes = 1024 * mb, freeBytes = 900 * mb, reserveBytes = reserve)
        assertNull(full.problemFor(null))
        assertTrue(full.lowSpace)
        val over = full.copy(usedBytes = 1025 * mb)
        assertEquals(DownloadSpaceProblem.LIMIT_REACHED, over.problemFor(null))
    }
}
