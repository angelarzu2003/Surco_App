package dev.angel.sonora.engine.streaming.catalog

import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pregunta en orden: si uno no contesta en [delayMs], el siguiente arranca en paralelo y gana el primero que traiga algo.
 * Una lista vacía solo vale si nadie más encontró nada: un "vacío" rápido no le gana a uno que sí tiene resultados y tarda.
 * Null si ninguno pudo contestar (cada llamada da null cuando falla).
 */
internal suspend fun <T> firstFound(calls: List<suspend () -> List<T>?>, delayMs: Long): List<T>? = coroutineScope {
    val answers = Channel<Answer<T>>(Channel.UNLIMITED)
    var launched = 0
    var finished = 0
    var found: List<T>? = null
    fun launchNext() {
        val call = calls[launched++]
        launch { answers.send(Answer(call())) }
    }
    while (found.isNullOrEmpty() && finished < calls.size) {
        if (finished == launched) launchNext()
        val answer = if (launched < calls.size) withTimeoutOrNull(delayMs) { answers.receive() } else answers.receive()
        if (answer == null) {
            launchNext()
        } else {
            finished++
            found = answer.items ?: found
        }
    }
    coroutineContext.cancelChildren()
    found
}

private class Answer<T>(val items: List<T>?)
