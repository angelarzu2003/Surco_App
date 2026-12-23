package dev.angel.sonora.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.repository.ExportImportState
import dev.angel.sonora.core.domain.repository.ExportService
import dev.angel.sonora.core.domain.repository.SongPreview
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

/**
 * Lo que trae el archivo, antes de importar: cada lista con su casilla (marcadas las sugeridas; "Ver más tarde" no),
 * "Todas" / "Ninguna", su contenido al tocar la flecha, y "Me gusta" y el historial de escuchas aparte. Solo se crea lo
 * marcado.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImportChoiceSheet(
    choosing: ExportImportState.Choosing,
    previews: Map<Int, List<SongPreview?>?>,
    onPreview: (Int) -> Unit,
    onConfirm: (playlists: Set<Int>, liked: Boolean, history: Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    var selected by rememberSaveable(choosing) {
        mutableStateOf(choosing.playlists.filter { it.suggested }.map { it.index }.toSet())
    }
    var liked by rememberSaveable(choosing) { mutableStateOf(choosing.liked > 0) }
    var history by rememberSaveable(choosing) { mutableStateOf(choosing.history > 0) }
    var open by rememberSaveable(choosing) { mutableStateOf<Int?>(null) }
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    val service = stringResource(
        if (choosing.service == ExportService.SPOTIFY) SettingsR.string.import_choice_spotify else SettingsR.string.import_choice_youtube,
    )

    // Un archivo puede traer solo el historial o solo "Me gusta": entonces no se habla de listas.
    val hasLists = choosing.playlists.isNotEmpty()
    SonoraSheet(onDismissRequest = onCancel, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(
            stringResource(if (hasLists) SettingsR.string.import_choice_title else SettingsR.string.import_choice_title_plain, service),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
        )
        Text(
            stringResource(if (hasLists) SettingsR.string.import_choice_desc else SettingsR.string.import_choice_desc_plain),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp),
        )
        if (hasLists) {
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = { selected = choosing.playlists.map { it.index }.toSet() }) {
                    Text(stringResource(SettingsR.string.import_choice_all))
                }
                TextButton(onClick = { selected = emptySet() }) { Text(stringResource(SettingsR.string.import_choice_none)) }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = LIST_MAX_HEIGHT)) {
            items(choosing.playlists, key = { it.index }) { choice ->
                val checked = choice.index in selected
                fun toggle() {
                    selected = if (checked) selected - choice.index else selected + choice.index
                }
                ListItem(
                    headlineContent = { Text(choice.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(pluralStringResource(SettingsR.plurals.import_choice_songs, choice.songs, choice.songs)) },
                    leadingContent = { Checkbox(checked = checked, onCheckedChange = { toggle() }) },
                    trailingContent = {
                        val shown = open == choice.index
                        IconButton(onClick = {
                            open = if (shown) null else choice.index
                            if (!shown) onPreview(choice.index)
                        }) {
                            Icon(
                                if (shown) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = stringResource(SettingsR.string.import_choice_show, choice.name),
                            )
                        }
                    },
                    colors = transparent,
                    modifier = Modifier.clickable(role = Role.Checkbox, onClick = ::toggle),
                )
                if (open == choice.index) PreviewSongs(previews[choice.index])
            }
            if (choosing.liked > 0) {
                item(key = "liked") {
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.import_choice_liked)) },
                        supportingContent = {
                            Text(pluralStringResource(SettingsR.plurals.import_choice_songs, choosing.liked, choosing.liked))
                        },
                        leadingContent = { Checkbox(checked = liked, onCheckedChange = { liked = it }) },
                        colors = transparent,
                        modifier = Modifier.clickable(role = Role.Checkbox) { liked = !liked },
                    )
                }
            }
            if (choosing.history > 0) {
                item(key = "history") {
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.import_choice_history)) },
                        supportingContent = {
                            Text(pluralStringResource(SettingsR.plurals.import_choice_plays, choosing.history, choosing.history))
                        },
                        leadingContent = { Checkbox(checked = history, onCheckedChange = { history = it }) },
                        colors = transparent,
                        modifier = Modifier.clickable(role = Role.Checkbox) { history = !history },
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(Dimens.ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) { Text(stringResource(SettingsR.string.import_choice_cancel)) }
            val count = selected.size
            PrimaryButton(onClick = { onConfirm(selected, liked, history) }, enabled = count > 0 || liked || history) {
                // "Importar (0)" con el historial marcado parecía que no iba a hacer nada.
                Text(
                    if (count > 0) {
                        stringResource(SettingsR.string.import_choice_confirm, count)
                    } else {
                        stringResource(SettingsR.string.import_choice_confirm_plain)
                    },
                )
            }
        }
    }
}

/** El contenido de una lista: título y artista; lo que ya no existe en YouTube, atenuado. */
@Composable
private fun PreviewSongs(songs: List<SongPreview?>?) {
    val modifier = Modifier.padding(start = PREVIEW_INDENT, end = Dimens.ScreenPadding, bottom = 8.dp)
    if (songs == null) {
        Row(modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.padding(end = 12.dp).heightIn(max = 20.dp), strokeWidth = 2.dp)
            Text(stringResource(SettingsR.string.import_choice_loading), style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    Column {
        songs.forEachIndexed { index, song -> PreviewLine(index, song, modifier) }
    }
}

@Composable
private fun PreviewLine(index: Int, song: SongPreview?, modifier: Modifier) {
    val text = song?.let { if (it.artist.isBlank()) it.title else "${it.title} · ${it.artist}" }
        ?: stringResource(SettingsR.string.import_choice_missing)
    Text(
        "${index + 1}. $text",
        style = MaterialTheme.typography.bodySmall,
        color = if (song == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

private val LIST_MAX_HEIGHT = 420.dp
private val PREVIEW_INDENT = 72.dp
