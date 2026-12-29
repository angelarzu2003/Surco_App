package dev.angel.sonora.core.domain.repository

/**
 * Registro de cómo va la app (pedido del dueño, 29/11: "que esté recopilando la información de la experiencia de la app,
 * por si falla ahí salga el problema"): pantallas, reproducción, transmisión, errores, memoria y cierres. Nunca datos
 * del usuario: ni canciones, ni búsquedas, ni listas, ni direcciones, ni cuentas. Guarda solo lo último (unos 2 MB), sin
 * opción para apagarlo, y no sale del teléfono hasta que la persona manda un reporte ("Reportar un problema" lo adjunta).
 */
interface Diagnostics {
    /** Algo que pasó en [area] ("pantalla", "reproducción", "transmitir"…). */
    fun event(area: String, message: String)

    /** Todo el registro, con versión y teléfono al principio; null si está vacío. */
    suspend fun text(): String?

    suspend fun clear()
}
