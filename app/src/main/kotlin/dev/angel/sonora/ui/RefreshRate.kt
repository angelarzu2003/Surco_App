package dev.angel.sonora.ui

import android.app.Activity
import android.os.Build
import android.view.Display
import dev.angel.sonora.core.domain.model.AppSettings
import kotlin.math.abs

/**
 * Pide al sistema el modo de pantalla con la frecuencia elegida en Ajustes (60/90/120 Hz o la máxima).
 * Muchos teléfonos dejan las apps en 60 Hz salvo que lo pidan; con esto las animaciones de Compose, que siguen
 * el vsync de la pantalla, corren a 120 Hz donde se pueda. Solo se eligen modos con la resolución actual para
 * no provocar un cambio de resolución.
 */
fun Activity.applyRefreshRate(hz: Int) {
    val display: Display = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else null) ?: legacyDisplay() ?: return
    val current = display.mode
    val modes = display.supportedModes.filter {
        it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
    }.ifEmpty { listOf(current) }
    val target = if (hz == AppSettings.REFRESH_RATE_MAX) {
        modes.maxBy { it.refreshRate }
    } else {
        modes.minBy { abs(it.refreshRate - hz) }
    }
    val attributes = window.attributes
    if (attributes.preferredDisplayModeId == target.modeId && attributes.preferredRefreshRate == target.refreshRate) return
    attributes.preferredDisplayModeId = target.modeId
    attributes.preferredRefreshRate = target.refreshRate
    window.attributes = attributes
}

/** Android 10 o menos no tiene `Activity.display`. */
@Suppress("DEPRECATION")
private fun Activity.legacyDisplay(): Display? = windowManager.defaultDisplay
