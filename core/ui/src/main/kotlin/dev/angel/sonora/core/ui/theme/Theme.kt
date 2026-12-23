package dev.angel.sonora.core.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.ThemeMode

/**
 * Tokens de color del estilo "vidrio líquido": fondos neutros casi sin color, el acento solo en lo
 * importante, y superficies que en realidad son vidrio translúcido (ver core/ui/glass).
 */
private object Palette {
    val Accent = Color(0xFFFF4F7B)
    val AccentDeep = Color(0xFFE0245E)
    val Violet = Color(0xFF7C6CFF)

    val Night = Color(0xFF0A0A0F)
    val NightRaised = Color(0xFF15151C)
    val NightHigh = Color(0xFF1E1E27)
    val NightHighest = Color(0xFF282833)
    val OnNight = Color(0xFFF5F5F7)
    val OnNightMuted = Color(0xFF9C9CA8)

    val Day = Color(0xFFF2F2F6)
    val DayRaised = Color(0xFFFFFFFF)
    val DayHigh = Color(0xFFE9E9EF)
    val DayHighest = Color(0xFFDEDEE6)
    val OnDay = Color(0xFF111116)
    val OnDayMuted = Color(0xFF6B6B76)
}

private val DarkColors = darkColorScheme(
    primary = Palette.Accent,
    onPrimary = Color.White,
    primaryContainer = Palette.AccentDeep,
    onPrimaryContainer = Color.White,
    secondary = Palette.OnNight,
    onSecondary = Palette.Night,
    secondaryContainer = Palette.NightHighest,
    onSecondaryContainer = Palette.OnNight,
    tertiary = Palette.Violet,
    background = Palette.Night,
    onBackground = Palette.OnNight,
    surface = Palette.Night,
    onSurface = Palette.OnNight,
    surfaceVariant = Palette.NightRaised,
    onSurfaceVariant = Palette.OnNightMuted,
    surfaceContainerLowest = Palette.Night,
    surfaceContainerLow = Palette.NightRaised,
    surfaceContainer = Palette.NightRaised,
    surfaceContainerHigh = Palette.NightHigh,
    surfaceContainerHighest = Palette.NightHighest,
    inverseSurface = Palette.OnNight,
    inverseOnSurface = Palette.Night,
    // El botón de los avisos ("Deshacer"): el acento, no el lila de fábrica.
    inversePrimary = Palette.AccentDeep,
    outline = Color(0xFF3A3A46),
    outlineVariant = Color(0xFF26262F),
)

private val LightColors = lightColorScheme(
    primary = Palette.AccentDeep,
    onPrimary = Color.White,
    secondary = Palette.OnDay,
    onSecondary = Palette.Day,
    secondaryContainer = Palette.DayHighest,
    onSecondaryContainer = Palette.OnDay,
    tertiary = Palette.Violet,
    background = Palette.Day,
    onBackground = Palette.OnDay,
    surface = Palette.Day,
    onSurface = Palette.OnDay,
    surfaceVariant = Palette.DayRaised,
    onSurfaceVariant = Palette.OnDayMuted,
    surfaceContainerLowest = Palette.DayRaised,
    surfaceContainerLow = Palette.DayRaised,
    surfaceContainer = Palette.DayRaised,
    surfaceContainerHigh = Palette.DayHigh,
    surfaceContainerHighest = Palette.DayHighest,
    inverseSurface = Palette.OnDay,
    inverseOnSurface = Palette.Day,
    inversePrimary = Palette.Accent,
    outline = Color(0xFFC6C6D0),
    outlineVariant = Color(0xFFE2E2EA),
)

/** Colores de muestra de cada tema (fondo, vidrio, acento) para elegirlo en Ajustes. */
fun themeSwatches(mode: ThemeMode): List<Color> = when (mode) {
    ThemeMode.DARK -> listOf(Palette.Night, Palette.NightHighest, Palette.Accent)
    ThemeMode.LIGHT -> listOf(Palette.Day, Palette.DayHighest, Palette.AccentDeep)
    ThemeMode.PINK -> PastelPresets.byId(PastelPresets.DEFAULT).let { listOf(it.base, it.companion, Palette.AccentDeep) }
    ThemeMode.SYSTEM -> listOf(Palette.Night, Palette.Day, Palette.Accent)
}

/** true con el tema Rosa: el vidrio y el fondo usan sus tonos pastel (ver core/ui/glass). */
val LocalPastelTheme = staticCompositionLocalOf { false }

/** Tipografía limpia: títulos semibold (no negritas pesadas) y algo de aire entre letras. */
private val SonoraTypography = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontSize = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
        titleLarge = titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.Medium),
        bodyLarge = bodyLarge.copy(fontSize = 16.sp),
        bodyMedium = bodyMedium.copy(fontSize = 14.sp),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.Medium),
    )
}

private val SonoraShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun isAppInDarkTheme(settings: AppSettings): Boolean = when (settings.themeMode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT, ThemeMode.PINK -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun SonoraTheme(settings: AppSettings = AppSettings(), content: @Composable () -> Unit) {
    val dark = isAppInDarkTheme(settings)
    val pastel = if (settings.themeMode == ThemeMode.PINK) {
        remember(settings.pastelPalette, settings.customColor) { pastelColorsFor(settings) }
    } else {
        null
    }
    val colors: ColorScheme = when {
        pastel != null -> pastel.scheme

        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        dark -> DarkColors

        else -> LightColors
    }
    MaterialTheme(
        colorScheme = colors,
        typography = SonoraTypography,
        shapes = SonoraShapes,
    ) {
        // Fuera de un Surface/Scaffold el color de texto e íconos por defecto es negro;
        // así toda la app hereda el color correcto del tema (claro u oscuro).
        CompositionLocalProvider(
            LocalContentColor provides colors.onBackground,
            LocalPastelTheme provides (pastel != null),
            LocalPastelColors provides pastel,
            content = content,
        )
    }
}

/** La paleta guardada: una de las predeterminadas o la del color elegido en la rueda. */
fun pastelColorsFor(settings: AppSettings): PastelColors {
    val custom = settings.customColor
    return if (settings.pastelPalette == PastelPresets.CUSTOM && custom != null) {
        PastelColors.fromCustom(Color(custom))
    } else {
        PastelPresets.byId(settings.pastelPalette).let { PastelColors.from(it.base, it.companion) }
    }
}
