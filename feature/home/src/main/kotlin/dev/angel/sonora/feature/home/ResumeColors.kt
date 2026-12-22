package dev.angel.sonora.feature.home

import androidx.compose.ui.graphics.Color
import dev.angel.sonora.core.ui.theme.Hsl
import dev.angel.sonora.core.ui.theme.PastelColors

/** Degradado de la tarjeta "Sigue donde te quedaste": el color de la portada, oscuro para que el texto blanco se lea. */
internal data class ResumeColors(val top: Color, val bottom: Color) {
    companion object {
        /** Sin portada, o en Modo Eco (no se lee su color). */
        val Neutral = Color(0xFF3A3A4A)

        fun from(seed: Color): ResumeColors {
            val hsl = Hsl.of(seed)
            var top = hsl.copy(lightness = hsl.lightness.coerceIn(MIN_LIGHTNESS, MAX_LIGHTNESS))
            while (top.lightness > STEP && PastelColors.contrast(Color.White, top.color) < TEXT_CONTRAST) {
                top = top.copy(lightness = top.lightness - STEP)
            }
            return ResumeColors(top.color, top.copy(lightness = top.lightness * BOTTOM_SHADE).color)
        }

        private const val MIN_LIGHTNESS = 0.2f
        private const val MAX_LIGHTNESS = 0.45f
        private const val STEP = 0.01f
        private const val BOTTOM_SHADE = 0.55f

        /** Con margen sobre 4.5:1: encima van los surcos claros y el texto es algo transparente. */
        private const val TEXT_CONTRAST = 6f
    }
}
