package dev.angel.sonora.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R as UiR
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.CollageArtwork
import dev.angel.sonora.core.ui.component.MediaCard
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonTrackList
import dev.angel.sonora.core.ui.format.mixTitle
import dev.angel.sonora.core.ui.format.moodLabel
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.GlassChipGroup
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.home.R

/** Chips de estado de ánimo arriba de Inicio, como en YouTube Music. */
@Composable
internal fun MoodChips(selected: Mood?, onSelect: (Mood) -> Unit) {
    GlassChipGroup(
        options = Mood.entries,
        selected = selected,
        onSelect = onSelect,
        label = { moodLabel(it) },
        contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
    )
}

@Composable
internal fun MoodSection(state: MoodState) {
    val actions = LocalTrackActions.current
    val mix = state.mix
    when {
        mix == null -> SkeletonTrackList(rows = 3)

        mix.tracks.isEmpty() -> Text(
            stringResource(R.string.mood_empty),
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
 * Acciones de un mix: descargar (las próximas 50: el mix es infinito y se alarga al escucharlo) y reproducir todo.
 */
@Composable
internal fun MixActions(tracks: List<Track>) {
    val actions = LocalTrackActions.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { actions.downloadMix(tracks) }) {
            Icon(Icons.Rounded.DownloadForOffline, stringResource(UiR.string.mix_download))
        }
        PlayAllButton { actions.playRecommended(tracks) }
    }
}

@Composable
internal fun PlayAllButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
        Text(stringResource(R.string.home_play_all))
    }
}

/** Un mix por grupo de gusto: portada de cuatro canciones y los artistas que lo definen. */
@Composable
internal fun MixCarousel(mixes: List<Mix>, onPlay: (Mix) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
    ) {
        itemsIndexed(mixes, key = { _, mix -> mix.id }) { index, mix ->
            MediaCard(
                title = mixTitle(
                    mix,
                    mixes.take(index).count {
                        it.kind == MixKind.CLUSTER
                    },
                ),
                subtitle = mix.label,
                onClick = { onPlay(mix) },
            ) { artworkModifier ->
                CollageArtwork(
                    mix.tracks.mapNotNull {
                        it.artworkUri
                    }.distinct().take(COLLAGE),
                    contentDescription = null,
                    modifier = artworkModifier,
                )
            }
        }
    }
}

private const val COLLAGE = 4
