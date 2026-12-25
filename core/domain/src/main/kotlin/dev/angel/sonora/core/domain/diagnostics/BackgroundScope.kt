package dev.angel.sonora.core.domain.diagnostics

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retryWhen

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
 * Lo mismo para lo que hace una pantalla mientras está abierta (`ViewModel(screenScope())`): con el teléfono lleno, dar
 * "Me gusta" o cambiar un ajuste cerraba la app.
 */
fun screenScope(): CoroutineScope = backgroundScope(Dispatchers.Main.immediate)

/**
 * Para lo que alimenta una pantalla o trabaja toda la vida de la app: si la lectura falla (el teléfono lleno, la base
 * ocupada) se anota y se intenta de nuevo sola. Un flujo que falla una vez se termina para siempre: Inicio seguía en
 * "Cargando" aunque ya hubiera espacio, y la copia de tus datos dejaba de seguir los cambios, hasta cerrar y abrir Surco.
 */
fun <T> Flow<T>.keepTrying(what: ErrorCode = ErrorCode.APP_BACKGROUND_TASK): Flow<T> = retryWhen { cause, attempt ->
    if (cause !is Exception) return@retryWhen false
    // Se anota una vez: con el teléfono lleno falla igual en cada intento.
    if (attempt == 0L) Faults.note(what, cause)
    delay(RETRY_STEP_MS * (attempt + 1).coerceAtMost(RETRY_MAX_STEPS))
    true
}

/** Lo mismo para una sola lectura que una pantalla necesita para dejar de cargar: vuelve cuando sale bien. */
suspend fun <T> keepTrying(what: ErrorCode = ErrorCode.APP_BACKGROUND_TASK, read: suspend () -> T): T =
    flow { emit(read()) }.keepTrying(what).first()

private const val RETRY_STEP_MS = 2_000L
private const val RETRY_MAX_STEPS = 15L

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
