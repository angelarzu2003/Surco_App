package dev.angel.sonora.feature.home.recap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(GRADIENT_TOP, GRADIENT_MIDDLE, GRADIENT_BOTTOM)))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column {
            Label(stringResource(R.string.recap_brand))
            Text(periodLabel(recap.period, locale), style = TextStyle(color = INK, fontSize = 28.sp, fontWeight = FontWeight.Bold))
        }
        Column {
            Text(
                number.format(recap.minutes),
                style = TextStyle(color = INK, fontSize = 56.sp, fontWeight = FontWeight.Black, lineHeight = 58.sp),
            )
            Label(pluralStringResource(R.plurals.recap_minutes, recap.minutes.toInt().coerceAtLeast(0)))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Stat(number.format(recap.plays), stringResource(R.string.recap_plays))
            Stat(number.format(recap.distinctTracks), stringResource(R.string.recap_songs))
            Stat(number.format(recap.distinctArtists), stringResource(R.string.recap_artists))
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

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, style = TextStyle(color = INK, fontSize = 22.sp, fontWeight = FontWeight.Bold))
        Label(label)
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row {
        Text("$label  ", style = TextStyle(color = INK_MUTED, fontSize = 14.sp))
        Text(
            value,
            style = TextStyle(color = INK, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Label(text: String) {
    Text(text.uppercase(), style = TextStyle(color = INK_MUTED, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp))
}

/** Del acento de la app hacia el violeta y la noche, como el resto de Sonora. */
private val GRADIENT_TOP = Color(0xFFFF4F7B)
private val GRADIENT_MIDDLE = Color(0xFF7C6CFF)
private val GRADIENT_BOTTOM = Color(0xFF15151C)
private val INK = Color(0xFFF5F5F7)
private val INK_MUTED = Color(0xCCF5F5F7)
