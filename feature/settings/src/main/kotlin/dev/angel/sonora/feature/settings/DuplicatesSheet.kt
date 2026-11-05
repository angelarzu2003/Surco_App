package dev.angel.sonora.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.SecondaryButton
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonTrackList
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

/**
 * "Canciones repetidas": el mismo archivo varias veces en el teléfono (bajado dos veces, en dos carpetas). La primera
 * de cada grupo es la de mejor calidad; las demás se pueden borrar del teléfono (Android pide confirmación).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicatesSheet(onDismiss: () -> Unit, viewModel: DuplicatesViewModel = hiltViewModel()) {
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val actions = LocalTrackActions.current
    SonoraSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(SettingsR.string.duplicates_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
            )
            val current = groups
            when {
                current == null -> SkeletonTrackList(rows = 4)

                current.isEmpty() -> Text(
                    stringResource(SettingsR.string.duplicates_none),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(Dimens.ScreenPadding),
                )

                else -> {
                    val extras = current.flatMap { it.drop(1) }
                    Text(
                        stringResource(SettingsR.string.duplicates_summary, current.size, extras.size),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
                    )
                    SecondaryButton(
                        onClick = { actions.deleteFromDevice(extras) },
                        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
                    ) { Text(stringResource(SettingsR.string.duplicates_delete_all)) }
                    LazyColumn(Modifier.heightIn(max = LIST_MAX_HEIGHT)) {
                        current.forEach { group ->
                            val best = group.first()
                            item(key = "h_${best.id.value}") { SectionHeader(joinSubtitle(best.title, best.artist)) }
                            items(group, key = { it.id.value }) { track ->
                                val keep = track == group.first()
                                TrackRow(
                                    track = track,
                                    onClick = {},
                                    trailing = {
                                        if (keep) {
                                            Text(
                                                stringResource(SettingsR.string.duplicates_keep),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(end = 12.dp),
                                            )
                                        } else {
                                            IconButton(onClick = { actions.deleteFromDevice(listOf(track)) }) {
                                                Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.action_delete_from_device))
                                            }
                                        }
                                    },
                                )
                                // La carpeta distingue las copias (mismo nombre, distinto lugar).
                                track.folder?.let { folder ->
                                    Text(
                                        folder,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = Dimens.ScreenPadding + Dimens.RowArtwork + Dimens.ItemSpacing),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val LIST_MAX_HEIGHT = 520.dp
