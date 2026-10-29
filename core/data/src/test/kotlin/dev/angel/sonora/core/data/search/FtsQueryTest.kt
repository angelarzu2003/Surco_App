package dev.angel.sonora.core.data.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FtsQueryTest {

    @Test
    fun `each word becomes a prefix`() {
        assertEquals("luz* de* neón*", FtsQuery.build("Luz de Neón"))
    }

    @Test
    fun `fts operators and quotes are stripped`() {
        // En minúsculas "or" y "near" ya no son operadores de FTS4, solo palabras.
        assertEquals("a* b* or* c*", FtsQuery.build("\"a\" -b* OR(c)"))
        assertEquals("near* 2* x*", FtsQuery.build("NEAR/2 x"))
    }

    @Test
    fun `blank input gives no query`() {
        assertNull(FtsQuery.build("   "))
        assertNull(FtsQuery.build("*\"-"))
    }

    @Test
    fun `prefix match ignores accents and case`() {
        val tokens = FtsQuery.tokens("cafe tac")
        assertTrue(FtsQuery.matchesAllPrefixes("Café Tacvba", tokens))
        assertFalse(FtsQuery.matchesAllPrefixes("Caifanes", tokens))
    }

    @Test
    fun `like pattern escapes wildcards`() {
        assertEquals("%100\\% rock\\_n\\\\roll%", FtsQuery.likePattern(" 100% rock_n\\roll "))
    }
}
