package dev.angel.sonora.core.ui.season

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import dev.angel.sonora.core.ui.component.rememberMarqueeEnabled
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import java.time.LocalDate

/**
 * La nieve que cae sobre Inicio desde la Navidad de 2026 hasta el año nuevo (pedido del dueño). Se puede quitar con el botón
 * que sale mientras nieva o en Ajustes → Apariencia; el 2 de enero ya no hay nieve ni botones, y todo esto se puede borrar.
 */
@Stable
class SeasonalSnow internal constructor(context: Context) {
    private val saved = context.getSharedPreferences("felicitaciones", Context.MODE_PRIVATE)

    /** false: la persona la quitó. */
    var wanted by mutableStateOf(saved.getBoolean(KEY, true))
        private set

    fun set(on: Boolean) {
        wanted = on
        saved.edit { putBoolean(KEY, on) }
    }

    companion object {
        private const val KEY = "nieve-2026"
        private val FIRST_DAY = LocalDate.parse("2026-12-25")
        private val LAST_DAY = LocalDate.parse("2027-01-01")

        fun isSeason(date: LocalDate): Boolean = date in FIRST_DAY..LAST_DAY
    }
}

@Composable
fun rememberSeasonalSnow(): SeasonalSnow {
    val context = LocalContext.current
    return remember { SeasonalSnow(context.applicationContext) }
}

/** En modo Eco o con las animaciones de Android apagadas no nieva. */
@Composable
fun snowCanFall(): Boolean = !LocalEcoMode.current && rememberMarqueeEnabled()
