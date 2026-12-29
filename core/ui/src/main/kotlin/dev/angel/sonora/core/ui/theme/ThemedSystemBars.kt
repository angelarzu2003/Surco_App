package dev.angel.sonora.core.ui.theme

import android.content.res.Configuration
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

/**
 * La app ocupa toda la pantalla, y la hora, la batería y los botones del teléfono van con el tema de la app, no con el del
 * teléfono.
 *
 * Cada vez que la pantalla gira o cambia de tamaño, `enableEdgeToEdge` los repone con el primer estilo que recibió. Por eso
 * es uno solo y pregunta por el tema de ahora: con uno nuevo por cada tema salían negros sobre negro al girar.
 */
class ThemedSystemBars(private val activity: ComponentActivity) {
    /** Hasta saber cuál tema se eligió, el del teléfono. */
    private var dark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }

    fun update(dark: Boolean = this.dark) {
        this.dark = dark
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
}
