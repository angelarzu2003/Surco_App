package dev.angel.sonora.core.domain.diagnostics

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * Para trabajos que siguen aunque se cierre la pantalla (guardar la copia, buscar portadas, llevar el historial). Un error
 * que nadie atrapó ahí cerraba la app y cortaba la música, p. ej. al guardar con el teléfono lleno. Ahora se anota con
 * [what] y solo se pierde ese trabajo. Lo que no es una excepción (sin memoria, una clase rota) sí la cierra: seguir en
 * ese estado sería peor.
 */
fun backgroundScope(dispatcher: CoroutineDispatcher, what: ErrorCode = ErrorCode.APP_BACKGROUND_TASK): CoroutineScope = CoroutineScope(
    SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, error ->
        if (error is Exception) {
            Faults.note(what, error)
        } else {
            Thread.getDefaultUncaughtExceptionHandler()?.uncaughtException(Thread.currentThread(), error)
        }
    },
)

/**
 * Hace [block] en este alcance y espera su resultado, pero quien espera se puede ir ya. Una conexión que se queda colgada
 * no se puede interrumpir, y cancelar (se escribió otra cosa, se salió de la pantalla) o pasarse de un límite obligaba a
 * esperarla: la búsqueda corregida seguía con lo viejo hasta 13 s (prueba del 23/12/2026). Lo colgado termina solo.
 */
suspend fun <T> CoroutineScope.awaitDetached(block: suspend CoroutineScope.() -> T): T {
    val work = async(block = block)
    try {
        return work.await()
    } finally {
        work.cancel()
    }
}
