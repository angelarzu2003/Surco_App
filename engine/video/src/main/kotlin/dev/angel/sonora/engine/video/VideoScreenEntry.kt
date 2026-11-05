package dev.angel.sonora.engine.video

import android.content.Context
import android.content.Intent

/**
 * La pantalla de video vive en `:feature:video`. El servicio en segundo plano solo necesita abrirla al tocar su
 * notificación y saber si está en la ventana flotante, sin depender de las pantallas.
 */
interface VideoScreenEntry {
    fun intent(context: Context): Intent

    val isFloating: Boolean
}
