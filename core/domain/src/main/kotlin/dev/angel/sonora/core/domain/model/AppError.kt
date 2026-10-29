package dev.angel.sonora.core.domain.model

/** Errores tipados: la UI decide el texto, el dominio solo dice qué pasó. */
sealed interface AppError {
    data object PermissionDenied : AppError
    data object FileNotFound : AppError
    data object UnsupportedFormat : AppError
    data class Playback(val code: Int) : AppError
    data class Unexpected(val message: String?) : AppError
}
