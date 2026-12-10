package dev.angel.sonora.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.FolderNode
import dev.angel.sonora.core.domain.model.FolderSelection
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.FolderTree
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraTextField
import dev.angel.sonora.core.ui.folders.MusicFoldersSheet
import dev.angel.sonora.core.ui.folders.ReadingProgress
import dev.angel.sonora.core.ui.folders.friendlyFolderName
import dev.angel.sonora.core.ui.folders.rememberMusicFolderPicker
import dev.angel.sonora.core.ui.folders.rememberPhoneAccessRequest
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.GlassChip
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

/**
 * "Elegir carpetas": el explorador de carpetas de la app (Biblioteca → Carpetas → Administrar, y Ajustes → Carpetas).
 * Sin salir al selector del sistema: se recorre el árbol de las carpetas que tienen música, cada una con su casilla
 * (marca o quita la carpeta con todo lo que tiene dentro) y su número de canciones. Hay buscador, migas de pan para
 * volver a cualquier nivel y atajos (todas, ninguna, solo música, quitar las casi vacías). Todo se guarda al momento y
 * la biblioteca se actualiza sola. Sin el permiso de música, explica para qué es y lo pide con el diálogo de Android; el
 * selector del sistema queda solo como alternativa (tarjeta SD, USB).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoldersSettingsRoute(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val musicFolders by viewModel.musicFolders.collectAsStateWithLifecycle()
    val phoneAccess by viewModel.phoneAccess.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var path by rememberSaveable { mutableStateOf<String?>(null) }
    var managingFolders by rememberSaveable { mutableStateOf(false) }
    val askAccess = rememberPhoneAccessRequest(viewModel::rescan)
    val pickWithSystem = rememberMusicFolderPicker(viewModel::addFolder)

    val tree = remember(state.folders) { FolderTree.build(state.folders) }
    val current = path?.let { FolderTree.find(tree, it) }
    val goUp = {
        val trail = FolderTree.trail(tree, current?.path.orEmpty())
        path = trail.getOrNull(trail.lastIndex - 1)?.path
    }
    BackHandler(enabled = current != null && query.isBlank(), onBack = goUp)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(SettingsR.string.folders_choose_title)) },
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
            if (!phoneAccess) {
                item(key = "access") { AccessCard(onAllow = askAccess, onUseSystemPicker = pickWithSystem) }
            } else {
                item(key = "tools") {
                    Tools(
                        folders = state.folders,
                        excluded = state.settings.excludedFolders,
                        query = query,
                        onQuery = { query = it },
                        onSet = viewModel::setFoldersIncluded,
                    )
                }
                scanProgress?.let { progress ->
                    item(key = "progress") {
                        ReadingProgress(progress, Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp))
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
                folderRows(
                    folders = state.folders,
                    tree = tree,
                    current = current.takeIf { query.isBlank() },
                    query = query,
                    excluded = state.settings.excludedFolders,
                    onOpen = { path = it },
                    onUp = goUp,
                    onSet = viewModel::setFoldersIncluded,
                )
            }
            item(key = "system") {
                OtherPlaces(
                    pickedCount = musicFolders.size,
                    showPicker = phoneAccess,
                    onManage = { managingFolders = true },
                    onUseSystemPicker = pickWithSystem,
                )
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

/** Las filas del nivel actual (o, con el buscador, todas las carpetas que coinciden con su ruta completa). */
@Suppress("LongParameterList") // Todo es estado de la pantalla; agruparlo en una clase solo movería los parámetros.
private fun androidx.compose.foundation.lazy.LazyListScope.folderRows(
    folders: List<FolderSummary>,
    tree: List<FolderNode>,
    current: FolderNode?,
    query: String,
    excluded: Set<String>,
    onOpen: (String?) -> Unit,
    onUp: () -> Unit,
    onSet: (Collection<String>, Boolean) -> Unit,
) {
    val text = query.trim()
    if (text.isNotEmpty()) {
        val matches = folders.filter { it.path.contains(text, ignoreCase = true) }
        items(matches, key = { "m_${it.path}" }) { folder ->
            val node = FolderNode(folder.path, folder.path.trimEnd('/'), folder.trackCount, folder.trackCount, null, emptyList())
            FolderRow(node, checkState(listOf(folder.path), excluded), showPath = true, onOpen = null) { include ->
                onSet(listOf(folder.path), include)
            }
        }
        return
    }
    if (current != null) {
        item(key = "crumbs") { Breadcrumbs(FolderTree.trail(tree, current.path), onOpen = onOpen, onUp = onUp) }
    }
    val nodes = current?.children ?: tree
    items(nodes, key = { "n_${it.path}" }) { node ->
        val paths = folders.filter { it.path.startsWith(node.path) }.map { it.path }
        FolderRow(
            node = node,
            state = checkState(paths, excluded),
            showPath = false,
            onOpen = if (node.isLeaf) null else ({ onOpen(node.path) }),
        ) { include -> onSet(paths, include) }
    }
}

private fun checkState(paths: List<String>, excluded: Set<String>): ToggleableState {
    val included = paths.count { FolderSelection.isIncluded(it, excluded) }
    return when (included) {
        0 -> ToggleableState.Off
        paths.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
}

/** Una carpeta: casilla para incluirla con todo lo de dentro y, si tiene subcarpetas, la flecha para entrar. */
@Composable
private fun FolderRow(node: FolderNode, state: ToggleableState, showPath: Boolean, onOpen: (() -> Unit)?, onToggle: (Boolean) -> Unit) {
    val name = friendlyFolderName(node.name)
    val stateText = stringResource(
        when (state) {
            ToggleableState.On -> SettingsR.string.folders_state_in
            ToggleableState.Off -> SettingsR.string.folders_state_out
            ToggleableState.Indeterminate -> SettingsR.string.folders_state_some
        },
    )
    val subtitle = if (node.isLeaf) {
        songCount(node.totalCount)
    } else {
        joinSubtitle(songCount(node.totalCount), pluralStringResource(R.plurals.count_subfolders, node.children.size, node.children.size))
    }
    // Lo que queda fuera se ve apagado y lo dice con palabras: antes solo lo decía la casilla.
    val out = state == ToggleableState.Off
    val stateColor = when (state) {
        ToggleableState.On -> MaterialTheme.colorScheme.primary
        ToggleableState.Off -> MaterialTheme.colorScheme.onSurfaceVariant
        ToggleableState.Indeterminate -> MaterialTheme.colorScheme.tertiary
    }
    ListItem(
        headlineContent = { Text(name, maxLines = if (showPath) 2 else 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(stateText, style = MaterialTheme.typography.labelMedium, color = stateColor)
                Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        leadingContent = {
            Icon(
                if (out) Icons.Rounded.FolderOff else Icons.Rounded.Folder,
                contentDescription = null,
                tint = if (out) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TriStateCheckbox(
                    state = state,
                    onClick = { onToggle(state != ToggleableState.On) },
                    modifier = Modifier.semantics {
                        contentDescription = name
                        stateDescription = stateText
                    },
                )
                if (onOpen != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        // Tocar la fila entra en la carpeta; si no tiene subcarpetas, la marca o la quita.
        modifier = Modifier.alpha(if (out) OUT_ALPHA else 1f).clickable(
            role = if (onOpen != null) Role.Button else Role.Checkbox,
            onClickLabel = if (onOpen != null) stringResource(SettingsR.string.folders_open, name) else null,
            onClick = onOpen ?: { onToggle(state != ToggleableState.On) },
        ),
    )
}

/** Resumen, buscador y atajos para muchas carpetas a la vez. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tools(
    folders: List<FolderSummary>,
    excluded: Set<String>,
    query: String,
    onQuery: (String) -> Unit,
    onSet: (Collection<String>, Boolean) -> Unit,
) {
    val included = folders.filter { FolderSelection.isIncluded(it.path, excluded) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(SettingsR.string.folders_choose_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val left = folders.size - included.size
        val inLibrary = stringResource(
            SettingsR.string.folders_in_library,
            songCount(included.sumOf { it.trackCount }),
            pluralStringResource(R.plurals.count_music_folders, included.size, included.size),
        )
        val outside = if (left > 0) {
            stringResource(SettingsR.string.folders_out_of_library, pluralStringResource(R.plurals.count_music_folders, left, left))
        } else {
            null
        }
        Text(joinSubtitle(inLibrary, outside).orEmpty(), style = MaterialTheme.typography.titleSmall)
        // En vez de un atajo con nombre técnico ("Solo música…"), se dice qué carpetas parecen no ser música.
        val notMusic = included.filter { FolderSelection.looksLikeNonMusic(it.path) }
        if (notMusic.isNotEmpty()) NotMusicSuggestion(notMusic) { onSet(notMusic.map { it.path }, false) }
        SonoraTextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text(stringResource(R.string.folders_search)) },
            trailingIcon = {
                if (query.isEmpty()) {
                    Icon(Icons.Rounded.Search, contentDescription = null)
                } else {
                    IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Close, stringResource(R.string.action_clear)) }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val text = query.trim()
            val targets = folders.filter { text.isEmpty() || it.path.contains(text, ignoreCase = true) }.map { it.path }
            if (text.isEmpty()) {
                GlassChip(false, { onSet(targets, true) }, stringResource(R.string.folders_include_all))
                GlassChip(false, { onSet(targets, false) }, stringResource(R.string.folders_exclude_all))
                GlassChip(
                    false,
                    { onSet(folders.filter { it.trackCount < FEW_TRACKS }.map { it.path }, false) },
                    stringResource(R.string.folders_exclude_small, FEW_TRACKS),
                )
            } else {
                val count = targets.size
                GlassChip(false, { onSet(targets, true) }, pluralStringResource(R.plurals.folders_include_results, count, count))
                GlassChip(false, { onSet(targets, false) }, pluralStringResource(R.plurals.folders_exclude_results, count, count))
            }
        }
    }
}

/** Carpetas incluidas que parecen no ser música (WhatsApp, grabaciones, llamadas), por nombre, con un botón para quitarlas. */
@Composable
private fun NotMusicSuggestion(folders: List<FolderSummary>, onRemove: () -> Unit) {
    val names = folders.take(SUGGESTED_NAMES).map { friendlyFolderName(it.path.trimEnd('/').substringAfterLast('/')) }
        .joinToString() + if (folders.size > SUGGESTED_NAMES) "…" else ""
    GlassCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(SettingsR.string.folders_suggest_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(SettingsR.string.folders_suggest_body, names),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onRemove, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(SettingsR.string.folders_suggest_action))
            }
        }
    }
}

/** Dónde estás: la flecha sube un nivel y cada nombre de arriba lleva directo a ese nivel. */
@Composable
private fun Breadcrumbs(trail: List<FolderNode>, onOpen: (String?) -> Unit, onUp: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = Dimens.ScreenPadding), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onUp) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.folders_up)) }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(SettingsR.string.folders_root),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clickable { onOpen(null) },
            )
            trail.forEachIndexed { index, node ->
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val last = index == trail.lastIndex
                Text(
                    text = friendlyFolderName(node.name),
                    style = if (last) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                    color = if (last) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = if (last) Modifier else Modifier.clickable { onOpen(node.path) },
                )
            }
        }
    }
}

/** Sin permiso de música: qué es, por qué y un solo botón. El selector del sistema, como alternativa discreta. */
@Composable
private fun AccessCard(onAllow: () -> Unit, onUseSystemPicker: () -> Unit) {
    GlassCard(Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
            Text(
                stringResource(SettingsR.string.folders_access_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
            )
            Text(
                stringResource(SettingsR.string.folders_access_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrimaryButton(onClick = onAllow, modifier = Modifier.padding(top = 16.dp).fillMaxWidth()) {
                Text(stringResource(SettingsR.string.folders_access_allow))
            }
            TextButton(onClick = onUseSystemPicker, modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(SettingsR.string.folders_use_system_picker))
            }
        }
    }
}

/** Abajo: las carpetas que se eligieron con el selector de Android (tarjeta SD, USB) y cómo agregar otra. */
@Composable
private fun OtherPlaces(pickedCount: Int, showPicker: Boolean, onManage: () -> Unit, onUseSystemPicker: () -> Unit) {
    if (pickedCount == 0 && !showPicker) return
    Column(Modifier.padding(top = 16.dp)) {
        if (pickedCount > 0) {
            ListItem(
                headlineContent = { Text(stringResource(SettingsR.string.folders_other_places)) },
                supportingContent = { Text(pluralStringResource(R.plurals.count_music_folders, pickedCount, pickedCount)) },
                leadingContent = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(onClick = onManage),
            )
        }
        if (showPicker) {
            ListItem(
                headlineContent = { Text(stringResource(SettingsR.string.folders_use_system_picker)) },
                supportingContent = { Text(stringResource(SettingsR.string.folders_use_system_picker_desc)) },
                leadingContent = { Icon(Icons.Rounded.SdCard, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(onClick = onUseSystemPicker),
            )
        }
    }
}

/** "Quitar carpetas con pocas canciones": menos que esto suele ser un audio suelto, no un álbum. */
private const val FEW_TRACKS = 3

/** Cuántos nombres de carpetas se dicen en la sugerencia; las demás quedan en "…". */
private const val SUGGESTED_NAMES = 3

/** Las carpetas fuera de la biblioteca se ven apagadas. */
private const val OUT_ALPHA = 0.6f
