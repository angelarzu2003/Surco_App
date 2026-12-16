package dev.angel.sonora.core.ui.component

import android.provider.Settings
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Nombres de canciones que no caben: en vez de cortarse con "…", después de un momento se deslizan hacia la izquierda
 * (lo del principio se va por la izquierda y lo que faltaba sale por la derecha) y vuelven a empezar, en bucle, hasta
 * verse completos. Si el nombre cabe, se queda quieto. Con "Quitar animaciones" del sistema se corta como antes.
 */
@Composable
fun rememberMarqueeEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
}

/** El deslizamiento de [rememberMarqueeEnabled] para el texto de una sola línea al que se aplica. */
fun Modifier.titleMarquee(enabled: Boolean): Modifier = if (enabled) {
    basicMarquee(
        iterations = Int.MAX_VALUE,
        initialDelayMillis = MARQUEE_START_DELAY_MS,
        repeatDelayMillis = MARQUEE_REPEAT_DELAY_MS,
        spacing = MarqueeSpacing(MARQUEE_GAP),
        velocity = MARQUEE_VELOCITY,
    )
} else {
    this
}

/** Lo que se espera antes de empezar a deslizar (para leer el principio con calma) y entre vuelta y vuelta. */
private const val MARQUEE_START_DELAY_MS = 1_500
private const val MARQUEE_REPEAT_DELAY_MS = 2_000
private val MARQUEE_GAP = 48.dp
private val MARQUEE_VELOCITY = 30.dp
