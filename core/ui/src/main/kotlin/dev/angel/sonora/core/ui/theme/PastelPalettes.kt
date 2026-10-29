package dev.angel.sonora.core.ui.theme

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.angel.sonora.core.ui.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Combinación del tema Rosa: [base] es el rosa que predomina (fondo) y [companion] el color que lo acompaña (manchas
 * del fondo, contenedores y el tercer acento). El resto de la paleta sale de estos dos con [PastelColors.from].
 */
@Immutable
data class PastelPreset(val id: String, @StringRes val label: Int, val base: Color, val companion: Color)

/** Paletas listas para elegir en Ajustes; el rosa domina en todas. */
object PastelPresets {
    const val CUSTOM = "custom"
    const val DEFAULT = "bubblegum"

    val all: List<PastelPreset> = listOf(
        PastelPreset(DEFAULT, R.string.palette_bubblegum, Color(0xFFF6C9DC), Color(0xFFD9C8FF)),
        PastelPreset("matcha", R.string.palette_matcha, Color(0xFFF4CADB), Color(0xFFB5CC9A)),
        PastelPreset("strawberry", R.string.palette_strawberry, Color(0xFFF7C3D4), Color(0xFFFCE7CC)),
        PastelPreset("lavender", R.string.palette_lavender, Color(0xFFF2C8E0), Color(0xFFC9B6F2)),
        PastelPreset("peach", R.string.palette_peach, Color(0xFFF8CBD5), Color(0xFFFFC8A8)),
        PastelPreset("mint", R.string.palette_mint, Color(0xFFF5C8DA), Color(0xFFB2E8D4)),
        PastelPreset("cotton_candy", R.string.palette_cotton_candy, Color(0xFFF7CCE1), Color(0xFFBCD9F5)),
        PastelPreset("lemonade", R.string.palette_lemonade, Color(0xFFF9CCD9), Color(0xFFFBEAA0)),
        PastelPreset("cherry", R.string.palette_cherry, Color(0xFFF1B3CB), Color(0xFFF9D9E4)),
        PastelPreset("coral", R.string.palette_coral, Color(0xFFF8C5CF), Color(0xFFFFB3A6)),
        PastelPreset("caramel", R.string.palette_caramel, Color(0xFFF3C9D6), Color(0xFFE6C29E)),
        PastelPreset("cloud", R.string.palette_cloud, Color(0xFFFFE3EE), Color(0xFFE8DDFF)),
    )

    fun byId(id: String): PastelPreset = all.firstOrNull { it.id == id } ?: all.first()
}

/** Todo lo que el tema Rosa pinta: la paleta de Material, el vidrio y las manchas del fondo. */
@Immutable
data class PastelColors(val scheme: ColorScheme, val glass: Color, val blobs: List<Color>) {
    companion object {
        /** Paleta completa a partir del rosa base y su acompañante; textos y acento siempre legibles (4.5:1). */
        fun from(base: Color, companion: Color): PastelColors {
            val (hue, saturation) = Hsl.of(base)
            val raised = Hsl(hue, saturation, RAISED_LIGHTNESS).color
            val high = Hsl(hue, saturation, HIGH_LIGHTNESS).color
            val highest = Hsl(hue, saturation, HIGHEST_LIGHTNESS).color
            val accent = darkenUntil(Hsl(hue, max(saturation, ACCENT_MIN_SATURATION), ACCENT_START_LIGHTNESS)) {
                contrast(Color.White, it) >= TEXT_CONTRAST && contrast(base, it) >= ACCENT_ON_BACKGROUND_CONTRAST
            }
            val ink = Hsl(hue, INK_SATURATION, INK_LIGHTNESS).color
            val muted = darkenUntil(Hsl(hue, MUTED_SATURATION, MUTED_START_LIGHTNESS)) { contrast(base, it) >= TEXT_CONTRAST }
            val (companionHue, companionSaturation) = Hsl.of(companion)
            val companionInk = darkenUntil(Hsl(companionHue, max(companionSaturation, ACCENT_MIN_SATURATION), ACCENT_START_LIGHTNESS)) {
                contrast(Color.White, it) >= TEXT_CONTRAST
            }
            val scheme = lightColorScheme(
                primary = accent,
                onPrimary = Color.White,
                primaryContainer = highest,
                onPrimaryContainer = ink,
                secondary = muted,
                onSecondary = Color.White,
                secondaryContainer = high,
                onSecondaryContainer = ink,
                tertiary = companionInk,
                onTertiary = Color.White,
                tertiaryContainer = companion,
                onTertiaryContainer = ink,
                background = base,
                onBackground = ink,
                surface = base,
                onSurface = ink,
                surfaceVariant = raised,
                onSurfaceVariant = muted,
                surfaceContainerLowest = Color.White,
                surfaceContainerLow = raised,
                surfaceContainer = raised,
                surfaceContainerHigh = high,
                surfaceContainerHighest = highest,
                inverseSurface = ink,
                inverseOnSurface = raised,
                outline = Hsl(hue, saturation, OUTLINE_LIGHTNESS).color,
                outlineVariant = high,
                error = Color(0xFFC62844),
            )
            val blobs = listOf(
                Hsl(hue, saturation, BLOB_LIGHTNESS).color.copy(alpha = BLOB_ALPHA),
                companion.copy(alpha = BLOB_ALPHA),
                Hsl((hue + PEACH_SHIFT) % FULL_TURN, saturation, BLOB_LIGHTNESS).color.copy(alpha = SOFT_BLOB_ALPHA),
                companion.copy(alpha = SOFT_BLOB_ALPHA),
            )
            return PastelColors(scheme, glass = raised, blobs = blobs)
        }

        /** Paleta para un color elegido en la rueda: se vuelve pastel y su acompañante es el tono opuesto suave. */
        fun fromCustom(color: Color): PastelColors {
            val (hue, saturation) = Hsl.of(color)
            val pastelSaturation = saturation.coerceIn(CUSTOM_MIN_SATURATION, CUSTOM_MAX_SATURATION)
            val lightness = Hsl.of(color).lightness.coerceIn(CUSTOM_MIN_LIGHTNESS, CUSTOM_MAX_LIGHTNESS)
            val base = Hsl(hue, pastelSaturation, lightness).color
            val companion = Hsl((hue + COMPANION_SHIFT) % FULL_TURN, pastelSaturation, COMPANION_LIGHTNESS).color
            return from(base, companion)
        }

        /** El color del fondo cuando se elige [color] en la rueda (para la vista previa). */
        fun pastelBase(color: Color): Color = fromCustom(color).scheme.background

        private fun darkenUntil(start: Hsl, ok: (Color) -> Boolean): Color {
            var lightness = start.lightness
            while (lightness > MIN_LIGHTNESS && !ok(start.copy(lightness = lightness).color)) lightness -= LIGHTNESS_STEP
            return start.copy(lightness = lightness).color
        }

        fun contrast(a: Color, b: Color): Float {
            val (light, dark) = a.luminance().let { la -> b.luminance().let { lb -> max(la, lb) to min(la, lb) } }
            return (light + LUMINANCE_OFFSET) / (dark + LUMINANCE_OFFSET)
        }

        private const val RAISED_LIGHTNESS = 0.93f
        private const val HIGH_LIGHTNESS = 0.84f
        private const val HIGHEST_LIGHTNESS = 0.79f
        private const val OUTLINE_LIGHTNESS = 0.72f
        private const val BLOB_LIGHTNESS = 0.8f
        private const val ACCENT_MIN_SATURATION = 0.45f
        private const val ACCENT_START_LIGHTNESS = 0.5f
        private const val INK_SATURATION = 0.35f
        private const val INK_LIGHTNESS = 0.17f
        private const val MUTED_SATURATION = 0.3f
        private const val MUTED_START_LIGHTNESS = 0.4f
        private const val TEXT_CONTRAST = 4.5f
        private const val ACCENT_ON_BACKGROUND_CONTRAST = 3.5f
        private const val MIN_LIGHTNESS = 0.05f
        private const val LIGHTNESS_STEP = 0.01f
        private const val LUMINANCE_OFFSET = 0.05f
        private const val BLOB_ALPHA = 0.75f
        private const val SOFT_BLOB_ALPHA = 0.55f
        private const val PEACH_SHIFT = 25f
        private const val COMPANION_SHIFT = 150f
        private const val FULL_TURN = 360f
        private const val CUSTOM_MIN_SATURATION = 0.12f
        private const val CUSTOM_MAX_SATURATION = 0.85f
        private const val CUSTOM_MIN_LIGHTNESS = 0.6f
        private const val CUSTOM_MAX_LIGHTNESS = 0.92f
        private const val COMPANION_LIGHTNESS = 0.82f
    }
}

/** Colores del tema Rosa elegido (null en los demás temas). */
val LocalPastelColors = staticCompositionLocalOf<PastelColors?> { null }

/** Tono, saturación y luminosidad (0–360, 0–1, 0–1). Los números son los de la conversión estándar HSL ↔ RGB. */
@Suppress("MagicNumber")
data class Hsl(val hue: Float, val saturation: Float, val lightness: Float) {
    val color: Color
        get() {
            val chroma = (1 - abs(2 * lightness - 1)) * saturation
            val section = hue / SECTOR
            val x = chroma * (1 - abs(section % 2 - 1))
            val (r, g, b) = when (section.toInt()) {
                0 -> Triple(chroma, x, 0f)
                1 -> Triple(x, chroma, 0f)
                2 -> Triple(0f, chroma, x)
                3 -> Triple(0f, x, chroma)
                4 -> Triple(x, 0f, chroma)
                else -> Triple(chroma, 0f, x)
            }
            val m = lightness - chroma / 2
            return Color((r + m).coerceIn(0f, 1f), (g + m).coerceIn(0f, 1f), (b + m).coerceIn(0f, 1f))
        }

    companion object {
        private const val SECTOR = 60f
        private const val FULL_TURN = 360f

        fun of(color: Color): Hsl {
            val maxChannel = max(color.red, max(color.green, color.blue))
            val minChannel = min(color.red, min(color.green, color.blue))
            val lightness = (maxChannel + minChannel) / 2
            val delta = maxChannel - minChannel
            if (delta == 0f) return Hsl(0f, 0f, lightness)
            val saturation = delta / (1 - abs(2 * lightness - 1))
            val hue = when (maxChannel) {
                color.red -> SECTOR * (((color.green - color.blue) / delta) % 6)
                color.green -> SECTOR * ((color.blue - color.red) / delta + 2)
                else -> SECTOR * ((color.red - color.green) / delta + 4)
            }
            return Hsl((hue + FULL_TURN) % FULL_TURN, saturation.coerceIn(0f, 1f), lightness)
        }
    }
}
