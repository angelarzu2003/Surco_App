package dev.angel.sonora.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R as UiR
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonTrackList
import dev.angel.sonora.core.ui.format.languageName
import dev.angel.sonora.core.ui.format.mixTitle
import dev.angel.sonora.core.ui.format.moodLabel
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.GlassChipGroup
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.tour.TourSpot
import dev.angel.sonora.core.ui.tour.tourSpot
import dev.angel.sonora.feature.home.R

/** Un chip de arriba de Inicio: un estado de ánimo, una estación por idioma o "+ Idioma". */
private sealed interface HomeChip {
    data class OfMood(val mood: Mood) : HomeChip

    data class OfLanguage(val code: String) : HomeChip

    data object AddLanguage : HomeChip
}

/**
 * Chips de estado de ánimo arriba de Inicio, como en YouTube Music, y detrás las estaciones por idioma (mejora 5.4 de
 * la IA): las de tu historial, las que agregaste y "+ Idioma". Sin estaciones ([languages] null) solo los ánimos.
 */
@Composable
internal fun HomeChips(
    mood: Mood?,
    language: String?,
    languages: List<String>?,
    onMood: (Mood) -> Unit,
    onLanguage: (String) -> Unit,
    onAddLanguage: () -> Unit,
) {
    val options = Mood.entries.map { HomeChip.OfMood(it) } +
        languages.orEmpty().map { HomeChip.OfLanguage(it) } +
        listOfNotNull(HomeChip.AddLanguage.takeIf { languages != null })
    val selected = mood?.let { HomeChip.OfMood(it) } ?: language?.let { HomeChip.OfLanguage(it) }
    GlassChipGroup(
        options = options,
        selected = selected,
        onSelect = { chip ->
            when (chip) {
                is HomeChip.OfMood -> onMood(chip.mood)
                is HomeChip.OfLanguage -> onLanguage(chip.code)
                HomeChip.AddLanguage -> onAddLanguage()
            }
        },
        label = { chip ->
            when (chip) {
                is HomeChip.OfMood -> moodLabel(chip.mood)
                is HomeChip.OfLanguage -> languageName(chip.code)
                HomeChip.AddLanguage -> stringResource(R.string.home_language_add)
            }
        },
        contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
    )
}

/**
 * "+ Idioma": todos los idiomas del modelo, por nombre; los marcados son los que agregaste (tocar otra vez los quita).
 * Los de tu historial ya salen solos.
 */
@Composable
internal fun LanguagePicker(all: List<String>?, chosen: Set<String>, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_language_pick)) },
        text = {
            if (all == null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                val named = all.map { it to languageName(it) }.sortedBy { it.second.lowercase() }
                LazyColumn(Modifier.heightIn(max = LANGUAGE_LIST_HEIGHT)) {
                    items(named, key = { it.first }) { (code, name) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onToggle(code) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = code in chosen, onCheckedChange = { onToggle(code) })
                            Text(name, Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.home_language_done)) } },
    )
}

private val LANGUAGE_LIST_HEIGHT = 420.dp

/** La lista del estado de ánimo o del idioma elegido arriba de Inicio (null mientras se arma). */
@Composable
internal fun StationSection(mix: Mix?, emptyText: String) {
    val actions = LocalTrackActions.current
    when {
        mix == null -> SkeletonTrackList(rows = 3)

        mix.tracks.isEmpty() -> Text(
            emptyText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
        )

        else -> {
            SectionHeader(mixTitle(mix), action = { MixActions(mix.tracks) })
            QuickPicks(mix.tracks) { index -> actions.playRecommended(mix.tracks, index) }
        }
    }
}

/** Arranque en frío: invita a elegir artistas y géneros. */
@Composable
internal fun OnboardingCard(onOpen: () -> Unit) {
    GlassCard(Modifier.padding(top = 12.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.home_onboarding_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.home_onboarding_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrimaryButton(onClick = onOpen, modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(R.string.home_onboarding_action))
            }
        }
    }
}

/**
 * Acciones de un mix: descargar (las próximas 50: el mix es infinito y se alarga al escucharlo) y reproducir todo. Las
 * dos son íconos: con "Reproducir todo" en texto, un nombre largo ("Similar a メリーバッド乙女") se partía en tres líneas.
 */
@Composable
internal fun MixActions(tracks: List<Track>) {
    val actions = LocalTrackActions.current
    GlassActions(
        downloadLabel = stringResource(UiR.string.mix_download),
        onDownload = { actions.downloadMix(tracks) },
        onPlay = { actions.playRecommended(tracks) },
    )
}

/** Descargar (las que aún no están en el teléfono) y reproducir "Selecciones rápidas". */
@Composable
internal fun QuickPicksActions(picks: List<Track>) {
    val actions = LocalTrackActions.current
    val messenger = LocalMessenger.current
    val resources = LocalResources.current
    val missing = remember(picks) { picks.filter { !it.playableOffline } }
    GlassActions(
        downloadLabel = stringResource(R.string.home_picks_download),
        onDownload = {
            actions.download(missing)
            // Con una sola ya avisa la propia descarga.
            if (missing.size > 1) {
                messenger.show(resources.getQuantityString(R.plurals.home_picks_downloading, missing.size, missing.size))
            }
        }.takeIf { missing.isNotEmpty() },
        onPlay = { actions.play(picks) },
        downloadModifier = Modifier.tourSpot(TourSpot.QUICK_DOWNLOAD),
    )
}

@Composable
private fun GlassActions(downloadLabel: String, onDownload: (() -> Unit)?, onPlay: () -> Unit, downloadModifier: Modifier = Modifier) {
    Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        onDownload?.let {
            LiquidIconButton(Icons.Rounded.Download, downloadLabel, onClick = it, modifier = downloadModifier, size = ACTION_SIZE)
        }
        LiquidIconButton(Icons.Rounded.PlayArrow, stringResource(R.string.home_play_all), onClick = onPlay, size = ACTION_SIZE)
    }
}

private val ACTION_SIZE = 38.dp
