package dev.angel.sonora.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.ui.theme.themeSwatches
import dev.angel.sonora.feature.settings.R

/** Orden en Ajustes: Rosa junto a Oscuro, que son los dos "personales". */
internal val THEME_ORDER = listOf(ThemeMode.DARK, ThemeMode.PINK, ThemeMode.LIGHT, ThemeMode.SYSTEM)

internal val ThemeMode.description: Int?
    get() = if (this == ThemeMode.PINK) R.string.theme_pink_desc else null

/** Tres puntos con el fondo, el vidrio y el acento del tema, para verlo antes de elegirlo. */
@Composable
internal fun ThemeSwatches(mode: ThemeMode) {
    val outline = MaterialTheme.colorScheme.outline
    Row(horizontalArrangement = Arrangement.spacedBy(SWATCH_OVERLAP)) {
        themeSwatches(mode).forEach { color ->
            Box(Modifier.size(22.dp).background(color, CircleShape).border(1.dp, outline, CircleShape))
        }
    }
}

/** Los puntos se enciman un poco, como una paleta. */
private val SWATCH_OVERLAP = (-6).dp
