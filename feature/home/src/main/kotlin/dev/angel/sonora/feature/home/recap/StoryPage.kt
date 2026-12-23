package dev.angel.sonora.feature.home.recap

import androidx.compose.ui.graphics.Color
import dev.angel.sonora.core.domain.model.Recap

/**
 * Las páginas de la historia; las que no tienen datos (sin descubrimiento, por ejemplo) se saltan. La de los minutos, si
 * todo vino de otra app: se sabe qué sonó, pero no cuánto, y un "0" gigante no dice nada.
 */
internal enum class StoryPage(val top: Color, val bottom: Color) {
    INTRO(INTRO_TOP, INTRO_BOTTOM),
    MINUTES(MINUTES_TOP, MINUTES_BOTTOM),
    ARTIST(ARTIST_TOP, ARTIST_BOTTOM),
    SONGS(SONGS_TOP, SONGS_BOTTOM),
    MOMENTS(MOMENTS_TOP, MOMENTS_BOTTOM),
    DISCOVERY(DISCOVERY_TOP, DISCOVERY_BOTTOM),
    FINAL(FINAL_TOP, FINAL_BOTTOM),
    ;

    companion object {
        fun of(recap: Recap): List<StoryPage> = entries.filter { page ->
            when (page) {
                MINUTES -> recap.minutes > 0
                ARTIST -> recap.topArtists.isNotEmpty()
                SONGS -> recap.topTracks.isNotEmpty()
                MOMENTS -> recap.favoriteHour != null || recap.favoriteMonth != null || recap.longestStreakDays > 1
                DISCOVERY -> recap.discovery != null
                else -> true
            }
        }
    }
}

/** Cada página con su degradado: del acento de la app hacia el violeta y la noche, como la tarjeta del resumen. */
private val INTRO_TOP = Color(0xFFFF4F7B)
private val INTRO_BOTTOM = Color(0xFF7C6CFF)
private val MINUTES_TOP = Color(0xFF7C6CFF)
private val MINUTES_BOTTOM = Color(0xFF15151C)
private val ARTIST_TOP = Color(0xFFFF8A4C)
private val ARTIST_BOTTOM = Color(0xFFB0306A)
private val SONGS_TOP = Color(0xFF2E7DFF)
private val SONGS_BOTTOM = Color(0xFF4A2C8C)
private val MOMENTS_TOP = Color(0xFF14A38E)
private val MOMENTS_BOTTOM = Color(0xFF1E2A6E)
private val DISCOVERY_TOP = Color(0xFFFFB84C)
private val DISCOVERY_BOTTOM = Color(0xFFFF4F7B)
private val FINAL_TOP = Color(0xFF2A2A35)
private val FINAL_BOTTOM = Color(0xFF15151C)
