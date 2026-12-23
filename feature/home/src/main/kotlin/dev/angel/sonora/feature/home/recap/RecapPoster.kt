package dev.angel.sonora.feature.home.recap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.angel.sonora.core.domain.model.Recap
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.feature.home.R
import java.text.NumberFormat
import java.util.Locale

/** También la usa quien la desliza: así no se ve cortada en seco. */
internal val PosterShape = RoundedCornerShape(28.dp)

/**
 * La tarjeta para compartir: colores fijos (se ve igual en tema claro u oscuro y en la imagen) y solo texto, sin
 * portadas, para que la captura no dependa de imágenes que aún se están cargando.
 */
@Composable
internal fun RecapPoster(recap: Recap, modifier: Modifier = Modifier) {
    val locale = LocalLocale.current.platformLocale
    val number = NumberFormat.getIntegerInstance(locale)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(PosterShape)
            .background(Brush.linearGradient(listOf(GRADIENT_TOP, GRADIENT_MIDDLE, GRADIENT_BOTTOM)))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column {
            Label(stringResource(R.string.recap_brand))
            Text(periodLabel(recap.period, locale), style = TextStyle(color = INK, fontSize = 28.sp, fontWeight = FontWeight.Bold))
        }
        if (recap.minutes > 0) Minutes(recap.minutes, number)
        // Los tres del mismo ancho: antes, con números grandes, "Artistas" se quedaba sin lugar y se escribía hacia abajo.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat(number.format(recap.plays), stringResource(R.string.recap_plays), Modifier.weight(1f))
            Stat(number.format(recap.distinctTracks), stringResource(R.string.recap_songs), Modifier.weight(1f))
            Stat(number.format(recap.distinctArtists), stringResource(R.string.recap_artists), Modifier.weight(1f))
        }
        if (recap.topArtists.isNotEmpty()) {
            Ranking(stringResource(R.string.recap_top_artists), recap.topArtists.map { it.name })
        }
        if (recap.topTracks.isNotEmpty()) {
            val artists = recap.topTracks.map { artistOrUnknown(it.track.artist) }
            Ranking(
                stringResource(R.string.recap_top_songs),
                recap.topTracks.mapIndexed { index, item -> "${item.track.title} · ${artists[index]}" },
            )
        }
        Details(recap, locale)
    }
}

/**
 * Los minutos de música en grande. Siempre en una línea: si el número no cabe (un año con 12 345 minutos), se achica
 * en vez de partirse. Desde una hora, también en horas.
 */
@Composable
private fun Minutes(minutes: Long, number: NumberFormat) {
    Column {
        Text(
            number.format(minutes),
            style = TextStyle(color = INK, fontWeight = FontWeight.Black),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = MIN_MINUTES_SP.sp, maxFontSize = MAX_MINUTES_SP.sp, stepSize = 2.sp),
        )
        Label(pluralStringResource(R.plurals.recap_minutes, minutes.toInt().coerceAtLeast(0)))
        if (minutes >= MINUTES_PER_HOUR) {
            val hours = roundedHours(minutes)
            Text(
                pluralStringResource(R.plurals.recap_hours, hours, number.format(hours)),
                style = TextStyle(color = INK_MUTED, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Details(recap: Recap, locale: Locale) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        recap.topGenres.firstOrNull()?.let { Fact(stringResource(R.string.recap_top_genre), it.name) }
        recap.averageBpm?.let { Fact(stringResource(R.string.recap_bpm), stringResource(R.string.recap_bpm_value, it.toInt())) }
        recap.favoriteHour?.let { Fact(stringResource(R.string.recap_favorite_hour), hourLabel(it, locale)) }
        recap.discovery?.let {
            Fact(stringResource(R.string.recap_discovery), "${it.track.title} · ${artistOrUnknown(it.track.artist)}")
        }
        if (recap.newTracks > 0) {
            Fact(
                stringResource(R.string.recap_new_songs),
                pluralStringResource(R.plurals.recap_new_songs_value, recap.newTracks, recap.newTracks),
            )
        }
    }
}

@Composable
private fun Ranking(title: String, lines: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Label(title)
        lines.forEachIndexed { index, line ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${index + 1}",
                    style = TextStyle(color = INK_MUTED, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    modifier = Modifier.width(22.dp),
                )
                Text(
                    line,
                    style = TextStyle(color = INK, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Un número con su nombre, cada uno en una línea: si no cabe, se achica (nunca se parte letra por letra). */
@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            value,
            style = TextStyle(color = INK, fontWeight = FontWeight.Bold),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = MIN_STAT_SP.sp, maxFontSize = MAX_STAT_SP.sp, stepSize = 1.sp),
        )
        Label(label, shrink = true)
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label  ", style = TextStyle(color = INK_MUTED, fontSize = 14.sp), maxLines = 1)
        Text(
            value,
            style = TextStyle(color = INK, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** Etiqueta en mayúsculas; con [shrink], se achica para caber en su columna en vez de partirse. */
@Composable
private fun Label(text: String, shrink: Boolean = false) {
    val style = TextStyle(color = INK_MUTED, fontWeight = FontWeight.SemiBold, letterSpacing = if (shrink) 0.5.sp else 1.sp)
    Text(
        text.uppercase(),
        style = if (shrink) style else style.copy(fontSize = 12.sp),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        autoSize = if (shrink) TextAutoSize.StepBased(MIN_LABEL_SP.sp, MAX_LABEL_SP.sp, stepSize = 0.5.sp) else null,
    )
}

internal const val MINUTES_PER_HOUR = 60L

/** A la más cercana: 236 minutos son casi 4 horas, no 3. */
internal fun roundedHours(minutes: Long): Int = ((minutes + MINUTES_PER_HOUR / 2) / MINUTES_PER_HOUR).toInt()
private const val MAX_MINUTES_SP = 56
private const val MIN_MINUTES_SP = 28
private const val MAX_STAT_SP = 22
private const val MIN_STAT_SP = 14
private const val MIN_LABEL_SP = 8

/** Chica para que las tres columnas queden iguales: a 12, "CANCIONES" no cabía y salía menor que sus vecinas (V2547A). */
private const val MAX_LABEL_SP = 10

/** Del acento de la app hacia el violeta y la noche, como el resto de Sonora. */
private val GRADIENT_TOP = Color(0xFFFF4F7B)
private val GRADIENT_MIDDLE = Color(0xFF7C6CFF)
private val GRADIENT_BOTTOM = Color(0xFF15151C)
private val INK = Color(0xFFF5F5F7)
private val INK_MUTED = Color(0xCCF5F5F7)
