package dev.angel.sonora.core.ui.actions

import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Muestra avisos (snackbar) a nivel de app. La acción corre en un scope de la app, no de la pantalla,
 * así "Deshacer" funciona aunque la pantalla que lo pidió ya se haya cerrado (p. ej. al borrar una lista).
 */
@Stable
interface Messenger {
    fun show(message: String, actionLabel: String? = null, onAction: (suspend () -> Unit)? = null)
}

object NoOpMessenger : Messenger {
    override fun show(message: String, actionLabel: String?, onAction: (suspend () -> Unit)?) = Unit
}

val LocalMessenger = staticCompositionLocalOf<Messenger> { NoOpMessenger }
