package dev.angel.sonora.ui

import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Rect
import dev.angel.sonora.R
import dev.angel.sonora.core.ui.R as UiR
import dev.angel.sonora.core.ui.tour.TourSpot

/** Las pantallas por las que pasa el paseo. */
internal enum class TourPlace(@StringRes val label: Int) {
    HOME(UiR.string.nav_home),
    PLAYER(R.string.guide_player),
    OFFLINE(UiR.string.nav_downloads),
    SETTINGS(UiR.string.action_settings),
}

/** Las paradas del paseo guiado ([GuidedTour]), en orden. Solo lo que estrena la 3.0.0 (pedido del dueño, 23/12). */
internal enum class TourStop(val spot: TourSpot, val place: TourPlace, @StringRes val title: Int, @StringRes val text: Int) {
    QUICK_DOWNLOAD(TourSpot.QUICK_DOWNLOAD, TourPlace.HOME, R.string.guide_download_title, R.string.guide_download_text),
    QUICK_ACCESS(TourSpot.QUICK_ACCESS, TourPlace.HOME, R.string.guide_access_title, R.string.guide_access_text),
    YEAR(TourSpot.YEAR, TourPlace.HOME, R.string.guide_year_title, R.string.guide_year_text),
    LYRICS(TourSpot.LYRICS, TourPlace.PLAYER, R.string.guide_lyrics_title, R.string.guide_lyrics_text),
    KEEP_CHARGING(TourSpot.KEEP_CHARGING, TourPlace.OFFLINE, R.string.guide_charging_title, R.string.guide_charging_text),
    WHATS_NEW(TourSpot.WHATS_NEW, TourPlace.SETTINGS, R.string.guide_again_title, R.string.guide_again_text),
}

/** Lo que de verdad se puede señalar ahora: sin canciones no hay nada en Inicio ni reproductor que abrir. */
internal fun stopsFor(atHome: Set<TourSpot>, hasSong: Boolean): List<TourStop> = TourStop.entries.filter { stop ->
    when (stop.place) {
        TourPlace.HOME -> stop.spot in atHome
        TourPlace.PLAYER -> hasSong
        TourPlace.OFFLINE, TourPlace.SETTINGS -> true
    }
}

/** Dónde va el cuadro (px): [top] y, si cabe junto a lo señalado, de qué lado queda su flecha. */
internal data class CardSpot(val top: Float, val arrow: Arrow?) {
    enum class Arrow { UP, DOWN }
}

/** Debajo de lo señalado si cabe; si no, encima; y si tampoco (teléfono acostado), abajo de la pantalla y sin flecha. */
internal fun cardSpot(hole: Rect, cardHeight: Float, gap: Float, safeTop: Float, safeBottom: Float): CardSpot {
    val below = hole.bottom + gap
    val above = hole.top - gap - cardHeight
    return when {
        below + cardHeight <= safeBottom -> CardSpot(below, CardSpot.Arrow.UP)
        above >= safeTop -> CardSpot(above, CardSpot.Arrow.DOWN)
        else -> CardSpot((safeBottom - cardHeight).coerceAtLeast(safeTop), arrow = null)
    }
}
