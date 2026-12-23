package dev.angel.sonora.core.domain.diagnostics

import dev.angel.sonora.core.domain.repository.ProblemCount
import dev.angel.sonora.core.domain.repository.ProblemEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportSummaryTest {

    private val lyrics = ProblemCount(ErrorCode.LYRICS_SEARCH, ErrorReason.TIMEOUT, times = 3, firstMs = 1, lastMs = 9, version = "3.0.0")

    private fun text(notes: SupportSummary.Notes, report: String? = null) = SupportSummary.text("TÍTULO", report, notes) { "hora $it" }

    @Test
    fun `each failure is explained in words with what to do`() {
        val recent = listOf(ProblemEntry(9, ErrorCode.LYRICS_SEARCH, ErrorReason.TIMEOUT, "SocketTimeoutException"))
        val text = text(SupportSummary.Notes(listOf(lyrics), recent, checks = emptyList(), sessions = emptyList()))

        assertTrue(text.contains("LET-01·R02  3 veces  (última: hora 9, versión 3.0.0)"))
        assertTrue(text.contains("Una fuente de letras no respondió. La respuesta tardó demasiado."))
        assertTrue(text.contains(ErrorReason.TIMEOUT.advice))
        assertTrue(text.contains("hora 9  LET-01·R02  SocketTimeoutException"))
        assertFalse("no es grave", text.contains("GRAVE"))
        assertFalse("lo que está vacío no sale", text.contains("REVISIÓN DE LA APP"))
        assertFalse(text.contains("QUÉ PASÓ"))
    }

    @Test
    fun `with nothing recorded it says so, and the last session goes first`() {
        val sessions = (1..20).map { "sesión $it" }
        val text = text(SupportSummary.Notes(emptyList(), emptyList(), listOf("Base de datos: bien"), sessions), report = "No suena\n\n")

        assertTrue(text.contains("Nada anotado."))
        assertTrue(text.contains("No suena"))
        assertTrue(text.indexOf("sesión 20") in 0 until text.indexOf("sesión 19"))
        assertFalse("solo las últimas 15", text.lines().contains("sesión 5"))
    }

    @Test
    fun `the mail carries only the first codes`() {
        assertEquals("LET-01·R02 (3)", SupportSummary.codes(listOf(lyrics)))
        assertEquals("", SupportSummary.codes(emptyList()))
        assertEquals(6, SupportSummary.codes(List(30) { lyrics }).split(", ").size)
    }
}
