package dev.angel.sonora.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import dev.angel.sonora.R

/**
 * Las páginas del recorrido ([WhatsNewTour]), solo con lo que estrena la 3.0.0. Cada una lleva su degradado (como los de "Tu
 * año en Surco"). [loopMs] es lo que dura su escena y [pose] el momento que se enseña quieto en Modo Eco o con las
 * animaciones del teléfono apagadas.
 */
internal enum class TourPage(
    val top: Color,
    val bottom: Color,
    @StringRes val title: Int,
    @StringRes val text: Int,
    val loopMs: Int,
    val pose: Float,
) {
    HOME(HOME_TOP, HOME_BOTTOM, R.string.tour_home_title, R.string.tour_home_text, loopMs = 5_000, pose = 0.7f),
    PLAYER(PLAYER_TOP, PLAYER_BOTTOM, R.string.tour_player_title, R.string.tour_player_text, loopMs = 7_000, pose = 0.38f),
    LYRICS(LYRICS_TOP, LYRICS_BOTTOM, R.string.tour_lyrics_title, R.string.tour_lyrics_text, loopMs = 7_500, pose = 0.6f),
    YEAR(YEAR_TOP, YEAR_BOTTOM, R.string.tour_year_title, R.string.tour_year_text, loopMs = 5_500, pose = 0.8f),
    WIDGET(WIDGET_TOP, WIDGET_BOTTOM, R.string.tour_widget_title, R.string.tour_widget_text, loopMs = 6_000, pose = 0.8f),
}

private val HOME_TOP = Color(0xFFFF4F7B)
private val HOME_BOTTOM = Color(0xFF4B3BB8)
private val PLAYER_TOP = Color(0xFF7C6CFF)
private val PLAYER_BOTTOM = Color(0xFF1E1440)
private val LYRICS_TOP = Color(0xFF14A38E)
private val LYRICS_BOTTOM = Color(0xFF1E2A6E)
private val YEAR_TOP = Color(0xFFFF8A4C)
private val YEAR_BOTTOM = Color(0xFF8E2459)
private val WIDGET_TOP = Color(0xFF2E7DFF)
private val WIDGET_BOTTOM = Color(0xFF3A2275)
