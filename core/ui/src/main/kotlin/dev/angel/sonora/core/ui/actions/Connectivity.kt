package dev.angel.sonora.core.ui.actions

import androidx.compose.runtime.compositionLocalOf

/** Si se puede escuchar en línea ahora (hay red y no está activo "Solo descargadas"). Lo provee la app. */
val LocalCanStream = compositionLocalOf { true }

/** Si no se escucha en línea porque está encendido "Solo descargadas" (y no por falta de red). Lo provee la app. */
val LocalDownloadedOnly = compositionLocalOf { false }
