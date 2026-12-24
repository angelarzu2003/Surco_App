package dev.angel.sonora.ui

import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Rect
import dev.angel.sonora.R
import dev.angel.sonora.core.ui.tour.TourSpot

/**
 * Las paradas del paseo guiado ([GuidedTour]), elegidas por el dueño (23/12). Todas están en Ajustes y van en el orden de
 * esa pantalla, para que solo baje.
 */
internal enum class TourStop(val spot: TourSpot, @StringRes val title: Int, @StringRes val text: Int) {
    RECOMMENDATIONS(TourSpot.RECOMMENDATIONS, R.string.guide_ia_title, R.string.guide_ia_text),
    CLEAN_NAMES(TourSpot.CLEAN_NAMES, R.string.guide_clean_title, R.string.guide_clean_text),
    RESTORE_NAMES(TourSpot.RESTORE_NAMES, R.string.guide_restore_title, R.string.guide_restore_text),
    VIDEOS(TourSpot.VIDEOS, R.string.guide_videos_title, R.string.guide_videos_text),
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
