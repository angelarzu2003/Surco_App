package dev.angel.sonora.core.ui.actions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * La misma acción con una vibración corta al tocarla (reproducir, siguiente, me gusta). Es la del sistema: si en los
 * ajustes del teléfono la vibración al tocar está apagada, no vibra.
 */
@Composable
fun withTouch(type: HapticFeedbackType = HapticFeedbackType.ContextClick, action: () -> Unit): () -> Unit {
    val haptics = LocalHapticFeedback.current
    return remember(haptics, type, action) {
        {
            haptics.performHapticFeedback(type)
            action()
        }
    }
}
