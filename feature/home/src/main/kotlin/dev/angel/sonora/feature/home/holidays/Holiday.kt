package dev.angel.sonora.feature.home.holidays

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.angel.sonora.core.ui.season.SeasonalSnow
import dev.angel.sonora.core.ui.season.rememberSeasonalSnow
import dev.angel.sonora.core.ui.season.snowCanFall
import dev.angel.sonora.feature.home.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay

/**
 * Las felicitaciones de Inicio (pedido del dueño), según la fecha del teléfono: cada tarjeta sale solo su día. La nieve cae
 * también los días de en medio ([SeasonalSnow]); el 2 de enero ya no queda nada.
 */
internal enum class Holiday(
    date: String,
    @StringRes val title: Int,
    @StringRes val message: Int,
    @StringRes val music: Int,
    @StringRes val search: Int,
    val closedKey: String,
) {
    CHRISTMAS(
        "2026-12-25",
        R.string.christmas_title,
        R.string.christmas_message,
        R.string.christmas_music,
        R.string.christmas_search,
        "navidad-2026-cerrada",
    ),
    NEW_YEAR(
        "2027-01-01",
        R.string.new_year_title,
        R.string.new_year_message,
        R.string.new_year_music,
        R.string.new_year_search,
        "ano-nuevo-2027-cerrada",
    ),
    ;

    private val day: LocalDate = LocalDate.parse(date)

    companion object {
        fun on(date: LocalDate): Holiday? = entries.firstOrNull { it.day == date }

        /** Lo que falta para que cambie el día: a medianoche la tarjeta sale o se quita aunque la app siga abierta. */
        fun msToNextDay(now: LocalDateTime): Long =
            ChronoUnit.MILLIS.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).coerceAtLeast(1)
    }
}

/**
 * [card]: la tarjeta de hoy, hasta que se cierre con la ✕. [snow]: si nieva ahora; una sola vez por apertura de la app
 * ([onSnowDone]) y mientras no se quite ([onSnowWanted]).
 */
@Stable
internal class HolidayGreeting(
    val card: Holiday?,
    val snow: Boolean,
    val onClose: () -> Unit = {},
    val onSnowDone: () -> Unit = {},
    val onSnowWanted: (Boolean) -> Unit = {},
) {
    /** La tarjeta para Inicio; su botón busca la música del día con [onSearch]. */
    fun slot(onSearch: (String) -> Unit): (@Composable () -> Unit)? = card?.let { holiday ->
        {
            val music = stringResource(holiday.search)
            HolidayCard(holiday, onPlayMusic = { onSearch(music) }, onClose = onClose)
        }
    }
}

/** null fuera de esas fechas. */
@Composable
internal fun rememberHolidayGreeting(): HolidayGreeting? {
    val context = LocalContext.current
    val moving = snowCanFall()
    val snow = rememberSeasonalSnow()
    val today = rememberToday()
    val holiday = Holiday.on(today)
    var closed by remember(holiday) { mutableStateOf(holiday != null && context.greetings().getBoolean(holiday.closedKey, false)) }
    var snowed by rememberSaveable { mutableStateOf(false) }
    if (!SeasonalSnow.isSeason(today)) return null
    return HolidayGreeting(
        card = holiday?.takeUnless { closed },
        snow = moving && snow.wanted && !snowed,
        onClose = {
            closed = true
            holiday?.let { context.greetings().edit { putBoolean(it.closedKey, true) } }
        },
        onSnowDone = { snowed = true },
        onSnowWanted = snow::set,
    )
}

/** Se vuelve a mirar al regresar a la app y, en estas fechas, a medianoche. */
@Composable
private fun rememberToday(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            today = LocalDate.now()
            while (SeasonalSnow.isSeason(today)) {
                delay(Holiday.msToNextDay(LocalDateTime.now()))
                today = LocalDate.now()
            }
        }
    }
    return today
}

private fun Context.greetings() = getSharedPreferences("felicitaciones", Context.MODE_PRIVATE)
