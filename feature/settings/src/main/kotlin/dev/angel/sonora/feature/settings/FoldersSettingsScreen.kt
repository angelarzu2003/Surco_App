package dev.angel.sonora.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.FolderSelection
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SonoraTextField
import dev.angel.sonora.core.ui.folders.MusicFoldersSheet
import dev.angel.sonora.core.ui.folders.foldersSummary
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.GlassChip
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

/**
 * Ajustes → Carpetas escaneadas. Pensada para quien tiene cientos de carpetas:
 * - Agrupadas por la carpeta de primer nivel (Music, Download, WhatsApp…): una casilla marca o quita todo el grupo.
 * - Buscador: "whatsapp" y "Quitar resultados" saca todas las que coincidan de un toque.
 * - Atajos: incluir todas, quitar todas, "Solo música" (quita notas de voz, llamadas, tonos, chats y podcasts) y
 *   quitar las que tienen muy pocas canciones.
 * Todo se guarda en una sola escritura y se vuelve a escanear una vez.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FoldersSettingsRoute(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val musicFolders by viewModel.musicFolders.collectAsStateWithLifecycle()
    val phoneAccess by viewModel.phoneAccess.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var managingFolders by rememberSaveable { mutableStateOf(false) }
    val excluded = state.settings.excludedFolders

    val filtered = remember(state.folders, query) {
        val text = query.trim()
        if (text.isEmpty()) state.folders else state.folders.filter { it.path.contains(text, ignoreCase = true) }
    }
    val groups = remember(filtered) { filtered.groupBy { FolderSelection.groupOf(it.path) }.toSortedMap(String.CASE_INSENSITIVE_ORDER) }
    val includedCount = state.folders.count { FolderSelection.isIncluded(it.path, excluded) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { Text(stringResource(R.string.folders_scan_title)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item(key = "picked") {
                GlassCard {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.folders_manage_title)) },
                        supportingContent = { Text(foldersSummary(musicFolders.size, phoneAccess)) },
                        leadingContent = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { managingFolders = true },
                    )
                }
            }
            item(key = "bulk") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        stringResource(R.string.folders_scan_summary, includedCount, state.folders.size),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    SonoraTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.folders_search)) },
                        trailingIcon = {
                            if (query.isEmpty()) {
                                Icon(Icons.Rounded.Search, contentDescription = null)
                            } else {
                                IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.action_clear)) }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val targets = filtered.map { it.path }
                        if (query.isBlank()) {
                            GlassChip(false, { viewModel.setFoldersIncluded(targets, true) }, stringResource(R.string.folders_include_all))
                            GlassChip(false, { viewModel.setFoldersIncluded(targets, false) }, stringResource(R.string.folders_exclude_all))
                            GlassChip(
                                false,
                                {
                                    viewModel.setFoldersIncluded(
                                        state.folders.filter { FolderSelection.looksLikeNonMusic(it.path) }.map { it.path },
                                        false,
                                    )
                                },
                                stringResource(R.string.folders_only_music),
                            )
                            GlassChip(
                                false,
                                {
                                    viewModel.setFoldersIncluded(
                                        state.folders.filter { it.trackCount < FEW_TRACKS }.map { it.path },
                                        false,
                                    )
                                },
                                stringResource(R.string.folders_exclude_small, FEW_TRACKS),
                            )
                        } else {
                            GlassChip(
                                false,
                                { viewModel.setFoldersIncluded(targets, true) },
                                stringResource(R.string.folders_include_results, targets.size),
                            )
                            GlassChip(
                                false,
                                { viewModel.setFoldersIncluded(targets, false) },
                                stringResource(R.string.folders_exclude_results, targets.size),
                            )
                        }
                    }
                }
            }
            if (state.folders.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(SettingsR.string.settings_folders_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Dimens.ScreenPadding),
                    )
                }
            }
            groups.forEach { (group, folders) ->
                // Con el buscador activo los grupos se abren solos: se ve todo lo que coincide.
                val open = query.isNotBlank() || group in expanded
                item(key = "g_$group") {
                    GroupRow(
                        group = group,
                        folders = folders,
                        excluded = excluded,
                        open = open,
                        onToggleOpen = { expanded = if (group in expanded) expanded - group else expanded + group },
                        onToggle = { include -> viewModel.setFoldersIncluded(folders.map { it.path }, include) },
                    )
                }
                if (open) {
                    items(folders, key = { "f_${it.path}" }) { folder ->
                        FolderRow(folder, excluded, Modifier.animateItem()) { viewModel.setFoldersIncluded(listOf(folder.path), it) }
                    }
                }
            }
        }
    }
    if (managingFolders) {
        MusicFoldersSheet(
            folders = musicFolders,
            phoneAccess = phoneAccess,
            progress = scanProgress,
            onAdd = viewModel::addFolder,
            onReplace = viewModel::replaceFolder,
            onRemove = viewModel::removeFolder,
            onRescan = viewModel::rescan,
            onDismiss = { managingFolders = false },
        )
    }
}

@Composable
private fun GroupRow(
    group: String,
    folders: List<FolderSummary>,
    excluded: Set<String>,
    open: Boolean,
    onToggleOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val included = folders.count { FolderSelection.isIncluded(it.path, excluded) }
    val checkState = when (included) {
        0 -> ToggleableState.Off
        folders.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    ListItem(
        headlineContent = { Text(group.trimEnd('/'), style = MaterialTheme.typography.titleMedium) },
        supportingContent = {
            Text(stringResource(R.string.folders_group_summary, included, folders.size, songCount(folders.sumOf { it.trackCount })))
        },
        leadingContent = {
            TriStateCheckbox(state = checkState, onClick = { onToggle(checkState != ToggleableState.On) })
        },
        trailingContent = {
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onToggleOpen),
    )
}

@Composable
private fun FolderRow(folder: FolderSummary, excluded: Set<String>, modifier: Modifier = Modifier, onToggle: (Boolean) -> Unit) {
    val included = FolderSelection.isIncluded(folder.path, excluded)
    ListItem(
        headlineContent = { Text(folder.name) },
        supportingContent = { Text(joinSubtitle(folder.path, songCount(folder.trackCount))) },
        leadingContent = { Checkbox(checked = included, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier
            .padding(start = 24.dp)
            .toggleable(value = included, role = Role.Checkbox, onValueChange = onToggle),
    )
}

/** "Quitar carpetas con pocas canciones": menos que esto suele ser un audio suelto, no un álbum. */
private const val FEW_TRACKS = 3
