package dev.angel.sonora.core.domain.repository

import kotlinx.coroutines.flow.StateFlow

/** Una versión de Sonora más nueva que la instalada: [url] es la página donde se descarga el APK. */
data class AppUpdate(val version: String, val url: String, val notes: String)

/** "Hay una versión nueva": se revisa al abrir la app; null si no hay (o no se pudo revisar). */
interface UpdateNotice {
    val available: StateFlow<AppUpdate?>

    fun check()
}
