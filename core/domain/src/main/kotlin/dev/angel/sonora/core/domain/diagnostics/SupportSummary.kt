package dev.angel.sonora.core.domain.diagnostics

import dev.angel.sonora.core.domain.repository.ProblemCount
import dev.angel.sonora.core.domain.repository.ProblemEntry

/**
 * El resumen que se lee primero en un reporte (`LEEME.txt`): qué contó la persona, qué ha fallado y por qué en palabras,
 * qué encontró la app al revisarse y cómo se ha usado. Así no hace falta buscar en miles de líneas de registro.
 */
object SupportSummary {
    private const val RECENT = 20
    private const val SESSIONS = 15
    private const val MAIL_CODES = 6
    private const val LINE = "────────────────────"

    class Notes(val counts: List<ProblemCount>, val recent: List<ProblemEntry>, val checks: List<String>, val sessions: List<String>)

    /** [report]: el texto del correo (null si se comparte solo el registro); [time] escribe la hora de un fallo. */
    fun text(title: String, report: String?, notes: Notes, time: (Long) -> String): String = buildString {
        appendLine(title)
        report?.let { section("QUÉ PASÓ", listOf(it.trim())) }
        section("QUÉ HA FALLADO", notes.counts.flatMap { explain(it, time) }.ifEmpty { listOf("Nada anotado.") })
        if (notes.recent.isNotEmpty()) {
            section("LO ÚLTIMO QUE FALLÓ", notes.recent.take(RECENT).map { "${time(it.atMs)}  ${it.code}  ${it.detail}".trimEnd() })
        }
        if (notes.checks.isNotEmpty()) section("REVISIÓN DE LA APP", notes.checks)
        if (notes.sessions.isNotEmpty()) section("CÓMO SE HA USADO", notes.sessions.takeLast(SESSIONS).reversed())
        appendLine()
        appendLine("Los códigos se explican en docs/codigos-de-error.md")
    }

    /** Para el cuerpo del correo: "REP-01·R05 (3), LET-01·R02 (1)". */
    fun codes(counts: List<ProblemCount>): String = counts.take(MAIL_CODES).joinToString { "${it.code} (${it.times})" }

    private fun explain(count: ProblemCount, time: (Long) -> String): List<String> {
        val times = if (count.times == 1) "1 vez" else "${count.times} veces"
        val serious = if (count.what.serious) "GRAVE  " else ""
        return listOf(
            "$serious${count.code}  $times  (última: ${time(count.lastMs)}, versión ${count.version})",
            "    ${count.what.what}. ${count.reason.what}.",
            "    Se nota: ${count.what.seen}",
            "    Qué hacer: ${count.reason.advice}",
        )
    }

    private fun StringBuilder.section(title: String, lines: List<String>) {
        appendLine()
        appendLine("$LINE $title")
        lines.forEach(::appendLine)
    }
}
