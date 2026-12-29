package dev.angel.sonora.core.ui.glass

import android.os.Build
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import dev.angel.sonora.core.ui.theme.ThemedSystemBars

/**
 * Hora, batería y botones del teléfono en blanco y sin franja detrás mientras una pantalla con su propio fondo oscuro tapa
 * la app: con el tema claro eran oscuros sobre el color. Se repite si cambia el tema o gira la pantalla, que los vuelven a
 * poner como los de la app ([ThemedSystemBars]). Con [navigation] en falso solo cambia lo de arriba (un video: negro arriba y
 * el fondo del tema abajo).
 */
@Composable
fun LightBarIcons(navigation: Boolean = true) {
    val window = LocalActivity.current?.window ?: return
    val dark = GlassDefaults.isDark()
    DisposableEffect(window, dark, navigation, LocalConfiguration.current) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val status = bars.isAppearanceLightStatusBars
        val buttons = bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = false
        if (navigation) {
            bars.isAppearanceLightNavigationBars = false
            window.shadeNavigationBar(false)
        }
        onDispose {
            if (navigation) {
                window.shadeNavigationBar(true)
                bars.isAppearanceLightNavigationBars = buttons
            }
            bars.isAppearanceLightStatusBars = status
        }
    }
}

/** La franja que Android pone detrás de los tres botones; con gestos no existe. */
private fun Window.shadeNavigationBar(shade: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) isNavigationBarContrastEnforced = shade
}
