package dev.angel.sonora.feature.playlists

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.format.mixTitle
import dev.angel.sonora.core.ui.format.reasonText
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.playlists.R as PlaylistsR

/**
 * "Sugerir canciones" (mejora 5.3 de la IA, ADR 0040): ~20 canciones que encajan con la lista, cada una con su motivo.
 * Tocar una la pone a sonar (con las demás sugerencias detrás); "+" la agrega y "Agregar todas" agrega las que falten.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistSuggestionsSheet(state: SuggestionsState, onAdd: (List<Track>) -> Unit, onDismiss: () -> Unit) {
    val actions = LocalTrackActions.current
    SonoraSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        when (state) {
            SuggestionsState.Loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            SuggestionsState.NotEnough -> Text(
                stringResource(PlaylistsR.string.playlist_suggestions_not_enough),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 24.dp),
            )

            is SuggestionsState.Ready -> {
                val tracks = state.mix.tracks
                Text(
                    mixTitle(state.mix),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
                )
                val missing = tracks.filterNot { it.id in state.added }
                PrimaryButton(
                    onClick = { onAdd(missing) },
                    enabled = missing.isNotEmpty(),
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
                ) {
                    Text(stringResource(PlaylistsR.string.playlist_suggestions_add_all))
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = LIST_MAX_HEIGHT)) {
                    itemsIndexed(state.mix.items, key = { _, item -> item.track.id.value }) { index, item ->
                        val added = item.track.id in state.added
                        val addLabel = if (added) PlaylistsR.string.playlist_suggestion_added else PlaylistsR.string.playlist_suggestion_add
                        WithReason(reasonText(item.reason)) {
                            TrackRow(
                                track = item.track,
                                onClick = { actions.playRecommended(tracks, index) },
                                trailing = {
                                    IconButton(onClick = { onAdd(listOf(item.track)) }, enabled = !added) {
                                        Icon(
                                            if (added) Icons.Rounded.Check else Icons.Rounded.Add,
                                            contentDescription = stringResource(addLabel),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** La fila de la canción y, debajo, por qué se sugiere ("Se parece a «…»"). */
@Composable
private fun WithReason(reason: String, row: @Composable () -> Unit) {
    Column {
        row()
        Text(
            reason,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = Dimens.ScreenPadding, end = Dimens.ScreenPadding, bottom = 6.dp),
        )
    }
}

private val LIST_MAX_HEIGHT = 520.dp
