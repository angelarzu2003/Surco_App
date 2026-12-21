package dev.angel.sonora.core.domain.repository

import kotlinx.coroutines.flow.StateFlow

/**
 * Registro de cómo va la app (pedido del dueño, 29/11: "que esté recopilando la información de la experiencia de la app,
 * por si falla ahí salga el problema"): pantallas, reproducción, transmisión, errores, memoria y cierres. Nunca datos
 * del usuario: ni canciones, ni búsquedas, ni listas, ni direcciones, ni cuentas. Guarda solo lo último (unos 2 MB) y
 * se puede mandar a soporte o descargar. Encendido de fábrica desde la 2.0.105 (quien lo apagó lo sigue teniendo apagado).
 */
interface Diagnostics {
    val enabled: StateFlow<Boolean>

    fun setEnabled(enabled: Boolean)

    /** Algo que pasó en [area] ("pantalla", "reproducción", "transmitir"…). Se ignora si el registro está apagado. */
    fun event(area: String, message: String)

    /** Todo el registro, con versión y teléfono al principio; null si está vacío. */
    suspend fun text(): String?

    suspend fun clear()
}
