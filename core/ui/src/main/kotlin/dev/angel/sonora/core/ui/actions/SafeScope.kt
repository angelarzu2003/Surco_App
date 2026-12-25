package dev.angel.sonora.core.ui.actions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.angel.sonora.core.domain.diagnostics.screenScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel

/**
 * Como [rememberCoroutineScope], para lo que se hace al tocar un botón (guardar, compartir, borrar): un error inesperado se
 * anota en vez de cerrar la app. No sirve para animaciones, que necesitan el de Compose.
 */
@Composable
fun rememberSafeScope(): CoroutineScope {
    val scope = remember { screenScope() }
    DisposableEffect(scope) { onDispose { scope.cancel() } }
    return scope
}
