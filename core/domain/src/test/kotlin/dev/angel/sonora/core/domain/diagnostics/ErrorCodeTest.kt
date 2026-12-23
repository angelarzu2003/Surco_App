package dev.angel.sonora.core.domain.diagnostics

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorCodeTest {

    private val glossary = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "docs/codigos-de-error.md") }
        .first { it.isFile }
        .readText()

    @Test
    fun `every code is unique, well written and belongs to an area`() {
        val codes = ErrorCode.entries.map { it.code }
        assertEquals("sin repetidos", codes.size, codes.toSet().size)
        codes.forEach { assertTrue(it, Regex("[A-Z]{3}-\\d{2}").matches(it)) }
        assertEquals("todas las partes tienen algún código", ErrorArea.entries.toSet(), ErrorCode.entries.map { it.area }.toSet())
        assertEquals(ErrorReason.entries.size, ErrorReason.entries.map { it.code }.toSet().size)
    }

    @Test
    fun `a code can be found again from its text`() {
        ErrorCode.entries.forEach { assertEquals(it, ErrorCode.of(it.code)) }
        ErrorReason.entries.forEach { assertEquals(it, ErrorReason.of(it.code)) }
        assertEquals(null, ErrorCode.of("XYZ-99"))
    }

    /** El glosario es lo que se abre al leer un reporte: si se agrega un código, tiene que estar ahí con el mismo texto. */
    @Test
    fun `the glossary explains every code with the same words`() {
        ErrorCode.entries.forEach { code ->
            val serious = if (code.serious) " **grave**" else ""
            assertTrue("falta ${code.code}", glossary.contains("| `${code.code}`$serious | ${code.what} | ${code.seen} |"))
        }
        ErrorReason.entries.forEach { reason ->
            assertTrue("falta ${reason.code}", glossary.contains("| `${reason.code}` | ${reason.what} | ${reason.advice} |"))
        }
        val listed = Regex("^\\| `([A-Z]{3}-\\d{2}|R\\d{2})`", RegexOption.MULTILINE).findAll(glossary).map { it.groupValues[1] }.toList()
        assertEquals("no sobra ninguno", (ErrorReason.entries.map { it.code } + ErrorCode.entries.map { it.code }), listed)
    }
}
