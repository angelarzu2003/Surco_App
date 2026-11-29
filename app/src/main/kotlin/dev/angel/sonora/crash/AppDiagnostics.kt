package dev.angel.sonora.crash

import dev.angel.sonora.core.domain.repository.Diagnostics

/** El registro de diagnóstico para lo que no se inyecta (la navegación de la UI). Lo pone SonoraApp al arrancar. */
object AppDiagnostics {
    @Volatile var log: Diagnostics? = null

    fun event(area: String, message: String) {
        log?.event(area, message)
    }
}
