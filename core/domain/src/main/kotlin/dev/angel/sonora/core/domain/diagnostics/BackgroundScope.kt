package dev.angel.sonora.core.domain.diagnostics

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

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
