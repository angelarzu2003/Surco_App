package dev.angel.sonora.feature.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.repository.ExportImportError
import dev.angel.sonora.core.domain.repository.ExportImportState
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.launchOrTell
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

/**
 * "Importar de otra app": cómo sacar tus listas de cada una, elegir el archivo, qué traer de él y cómo va. Si llega con
 * [initialFile] (elegido en Biblioteca) empieza sola. Se puede cerrar mientras busca: sigue en segundo plano.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceImportSheet(
    initialFile: String?,
    onDismiss: () -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    viewModel: ServiceImportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val previews by viewModel.previews.collectAsStateWithLifecycle()
    // Al girar el teléfono la hoja se rehace con el mismo archivo: solo se importa una vez.
    var started by rememberSaveable(initialFile) { mutableStateOf(false) }
    LaunchedEffect(initialFile) {
        if (initialFile != null && !started) viewModel.start(initialFile)
        started = true
    }
    val close = {
        viewModel.dismiss()
        onDismiss()
    }
    SonoraSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        when (val current = state) {
            is ExportImportState.Choosing -> ImportChoices(current, previews, viewModel::preview, viewModel::confirm, onCancel = close)

            else -> Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stringResource(SettingsR.string.service_import),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding).semantics { heading() },
                )
                when (current) {
                    ExportImportState.Reading -> Progress(
                        stringResource(SettingsR.string.service_import_reading),
                        progress = null,
                        onCancel = viewModel::cancel,
                    )

                    is ExportImportState.Matching -> Progress(
                        stringResource(R.string.link_import_matching, current.done, current.total),
                        progress = current.done.toFloat() / current.total.coerceAtLeast(1),
                        onCancel = viewModel::cancel,
                    )

                    is ExportImportState.Done -> Finished(current, close, onOpenPlaylist)

                    else -> Sources((current as? ExportImportState.Failed)?.reason, viewModel::start)
                }
            }
        }
    }
}

/** De dónde se puede traer: qué hacer en cada app y su página. [page]: donde se pide o se arma el archivo. */
private enum class Source(@StringRes val title: Int, @StringRes val steps: Int, val page: String) {
    PANDORA(
        SettingsR.string.import_from_pandora,
        SettingsR.string.import_from_pandora_steps,
        "https://www.tunemymusic.com/transfer/pandora-to-file",
    ),
    YOUTUBE_MUSIC(
        SettingsR.string.import_choice_youtube,
        SettingsR.string.import_from_youtube_steps,
        "https://takeout.google.com/",
    ),
    SPOTIFY(
        SettingsR.string.import_choice_spotify,
        SettingsR.string.import_from_spotify_steps,
        "https://www.spotify.com/account/privacy/",
    ),
    OTHER(
        SettingsR.string.import_from_other,
        SettingsR.string.import_from_other_steps,
        "https://www.tunemymusic.com/",
    ),
}

@Composable
private fun ColumnScope.Sources(failed: ExportImportError?, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { onPick(it.toString()) } }
    var open by rememberSaveable { mutableStateOf<Source?>(null) }
    Text(
        stringResource(failed?.let(::errorText) ?: SettingsR.string.service_import_intro),
        style = MaterialTheme.typography.bodyMedium,
        color = if (failed != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
    )
    Column {
        Source.entries.forEach { source ->
            SourceRow(source, shown = open == source, onToggle = { open = source.takeIf { it != open } })
        }
    }
    PrimaryButton(
        onClick = { pick.launchOrTell(context, IMPORT_MIMES) },
        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding).align(Alignment.End),
    ) { Text(stringResource(SettingsR.string.service_import_pick)) }
}

@Composable
private fun SourceRow(source: Source, shown: Boolean, onToggle: () -> Unit) {
    val links = LocalUriHandler.current
    ListItem(
        headlineContent = { Text(stringResource(source.title)) },
        trailingContent = { Icon(if (shown) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(
            role = Role.Button,
            onClickLabel = stringResource(SettingsR.string.import_from_how),
            onClick = onToggle,
        ).padding(horizontal = Dimens.ScreenPadding - ROW_PADDING),
    )
    AnimatedVisibility(shown) {
        Column(
            Modifier.padding(horizontal = Dimens.ScreenPadding).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(source.steps),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Sin vidrio: sobre la hoja se veía lo de detrás de ella.
            TextButton(modifier = Modifier.offset(x = -TEXT_BUTTON_PADDING), onClick = {
                try {
                    links.openUri(source.page)
                } catch (_: ActivityNotFoundException) {
                    // Sin navegador: los pasos ya dicen qué página es.
                } catch (_: IllegalArgumentException) {
                    // Compose lo cambia por esta otra excepción.
                }
            }) { Text(stringResource(SettingsR.string.import_from_open)) }
        }
    }
}

@Composable
private fun ColumnScope.Progress(text: String, progress: Float?, onCancel: () -> Unit) {
    val modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding)
    Text(text, modifier)
    if (progress == null) LinearProgressIndicator(modifier) else LinearProgressIndicator(progress = { progress }, modifier = modifier)
    Text(
        stringResource(R.string.link_import_background),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
    TextButton(onClick = onCancel, modifier = Modifier.padding(horizontal = Dimens.ScreenPadding).align(Alignment.End)) {
        Text(stringResource(SettingsR.string.import_choice_cancel))
    }
}

@Composable
private fun Finished(done: ExportImportState.Done, onClose: () -> Unit, onOpenPlaylist: (PlaylistId) -> Unit) {
    Text(doneText(done), Modifier.padding(horizontal = Dimens.ScreenPadding))
    if (done.unanswered) {
        Text(
            stringResource(SettingsR.string.import_done_unanswered),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
        )
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
    ) {
        val list = done.playlistId
        if (list != null) {
            TextButton(onClick = onClose) { Text(stringResource(SettingsR.string.service_import_close)) }
            PrimaryButton(onClick = {
                onClose()
                onOpenPlaylist(list)
            }) { Text(stringResource(R.string.link_import_open)) }
        } else {
            PrimaryButton(onClick = onClose) { Text(stringResource(SettingsR.string.service_import_close)) }
        }
    }
}

/** "128 de 140 canciones encontradas · 3 listas · 40 Me gusta": solo lo que trajo este archivo. */
@Composable
internal fun doneText(done: ExportImportState.Done): String {
    val parts = mutableListOf(stringResource(SettingsR.string.import_done_songs, done.songs, done.total))
    if (done.playlists > 0) parts += pluralStringResource(SettingsR.plurals.import_done_playlists, done.playlists, done.playlists)
    if (done.liked > 0) parts += pluralStringResource(SettingsR.plurals.import_done_liked, done.liked, done.liked)
    if (done.plays > 0) parts += pluralStringResource(SettingsR.plurals.import_choice_plays, done.plays, done.plays)
    return parts.joinToString(" · ")
}

@StringRes
internal fun errorText(reason: ExportImportError): Int = when (reason) {
    ExportImportError.NOT_AN_EXPORT -> SettingsR.string.service_import_not_export
    ExportImportError.UNREADABLE -> SettingsR.string.service_import_unreadable
    ExportImportError.OFFLINE -> SettingsR.string.service_import_offline
    ExportImportError.SEARCH_FAILED -> SettingsR.string.service_import_search_failed
    ExportImportError.EMPTY -> SettingsR.string.service_import_empty
}

/** Lo que Material ya deja a los lados de una fila y de un botón de texto: se descuenta para que todo empiece en la misma línea. */
private val ROW_PADDING = 16.dp
private val TEXT_BUTTON_PADDING = 12.dp

/** El .zip de Takeout o Spotify y las listas en CSV o M3U: cada explorador de archivos les pone un tipo distinto. */
private val IMPORT_MIMES = arrayOf(
    "application/zip",
    "application/x-zip-compressed",
    "application/octet-stream",
    "application/json",
    "application/vnd.ms-excel",
    "application/x-mpegurl",
    "application/vnd.apple.mpegurl",
    "audio/x-mpegurl",
    "audio/mpegurl",
    "text/*",
)
