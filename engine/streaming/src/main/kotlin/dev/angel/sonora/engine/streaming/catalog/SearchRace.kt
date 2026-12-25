package dev.angel.sonora.engine.streaming.catalog

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select

/**
 * Pregunta en orden: si uno no contesta en [delayMs], el siguiente arranca en paralelo y gana el primero que traiga algo.
 * Una lista vacía solo vale si nadie más encontró nada: un "vacío" rápido no le gana a uno que sí tiene resultados y tarda.
 * Null si ninguno pudo contestar (cada llamada da null cuando falla).
 *
 * Se espera con [select] y no con `withTimeoutOrNull { receive() }`: ahí una respuesta que llegaba justo al cumplirse
 * [delayMs] se perdía sin contarse, y la búsqueda se quedaba esperando una que ya había llegado.
 */
@OptIn(ExperimentalCoroutinesApi::class)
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
        val answer = select<Answer<T>?> {
            answers.onReceive { it }
            if (launched < calls.size) onTimeout(delayMs) { null }
        }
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
