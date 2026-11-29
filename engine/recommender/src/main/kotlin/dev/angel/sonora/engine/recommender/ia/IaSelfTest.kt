package dev.angel.sonora.engine.recommender.ia

import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * La comprobación interna con `prueba.json` (ADR 0035): los casos que la PC calculó (filas del historial, escalones,
 * 500 candidatas, el top 10 esperado y los primeros números del vector del usuario) se repiten en el teléfono. Si no
 * coinciden, algo del cálculo difiere de la PC (entradas, escalones, cuantización o el intérprete).
 */
internal object IaSelfTest {

    /** Un caso: si el top 10 salió igual y cuánto se alejó el vector del usuario. */
    data class CaseResult(val name: String, val top10Matches: Int, val sameOrder: Boolean, val maxUserDiff: Float, val top1Diff: Float) {
        val ok: Boolean get() = top10Matches == TOP && maxUserDiff <= USER_TOLERANCE
    }

    /** null si `prueba.json` no se entiende. */
    fun run(engine: IaEngine, json: String): List<CaseResult>? {
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
        val cases = root["casos"] as? JsonArray ?: return null
        return cases.mapNotNull { (it as? JsonObject)?.let { case -> runCase(engine, case) } }
    }

    private fun runCase(engine: IaEngine, case: JsonObject): CaseResult? {
        val history = case.ints("historial_filas") ?: return null
        val steps = case.ints("tiempo_escalones") ?: return null
        val candidates = case.ints("candidatas_filas") ?: return null
        val expected = case.ints("esperado_top10_filas") ?: return null
        val firstUser = case.floats("usuario_primeros8").orEmpty()
        val user = engine.userFromRows(history, steps) ?: return null
        val scores = engine.scoreRows(user, candidates)
        val top = candidates.indices.sortedByDescending { scores[it] }.take(TOP).map { candidates[it] }
        val userDiff = firstUser.indices.maxOfOrNull { abs(user[it] - firstUser[it]) } ?: 0f
        val top1 = case["puntaje_top1"]?.jsonPrimitive?.doubleOrNull?.toFloat()
        return CaseResult(
            name = case["nombre"]?.jsonPrimitive?.content.orEmpty(),
            top10Matches = top.count { it in expected },
            sameOrder = top == expected,
            maxUserDiff = userDiff,
            top1Diff = if (top1 != null && scores.isNotEmpty()) abs(scores.max() - top1) else 0f,
        )
    }

    /** Para el registro de diagnóstico: una línea por caso. */
    fun describe(results: List<CaseResult>): String = results.joinToString("; ") { r ->
        "${r.name}: top10 ${r.top10Matches}/$TOP${if (r.sameOrder) " (mismo orden)" else ""}, " +
            "usuario ±${"%.5f".format(r.maxUserDiff)}, top1 ±${"%.5f".format(r.top1Diff)}${if (r.ok) "" else " ⚠"}"
    }

    private fun JsonObject.ints(name: String): List<Int>? = (this[name] as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }

    private fun JsonObject.floats(name: String): List<Float>? =
        (this[name] as? JsonArray)?.mapNotNull { it.jsonPrimitive.doubleOrNull?.toFloat() }

    private const val TOP = 10

    /** La meta de la PC: los primeros números del usuario iguales hasta 1e-3. */
    const val USER_TOLERANCE = 1e-3f
}
