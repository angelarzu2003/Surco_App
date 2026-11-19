package dev.angel.sonora.feature.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SameSongKeyTest {

    @Test
    fun `the same song is recognized despite case and spaces`() {
        assertEquals(
            sameSongKey("The Less I Know The Better", "Tame Impala"),
            sameSongKey(" the less i  know the better", "TAME IMPALA "),
        )
    }

    @Test
    fun `a cover by another artist is not the same song`() {
        assertNotEquals(
            sameSongKey("The Less I Know The Better", "Tame Impala"),
            sameSongKey("The Less I Know The Better", "Andy Crisis"),
        )
    }
}
