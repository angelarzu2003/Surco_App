package dev.angel.sonora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.repository.LinkImportError
import dev.angel.sonora.core.domain.repository.LinkImportState
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SecondaryButton
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.component.SonoraTextField

/**
 * "Importar desde un enlace": pegar (o compartir a Sonora) el enlace de una lista de YouTube Music o Spotify crea una
 * lista con sus canciones. Si llega con [initialLink] (compartido), empieza sola. Se puede cerrar mientras busca.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkImportSheet(
    initialLink: String?,
    onDismiss: () -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    viewModel: LinkImportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var link by rememberSaveable(initialLink) { mutableStateOf(initialLink.orEmpty()) }
    // Al girar el teléfono, o si Android cerró la app y se vuelve a ella, la hoja se rehace con el mismo enlace: la lista se
    // importaba otra vez (24/12/2026).
    var started by rememberSaveable(initialLink) { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initialLink) {
        if (!initialLink.isNullOrBlank() && !started) viewModel.start(initialLink)
        started = true
    }
    LaunchedEffect(state) {
        // Ya importada y la app empezó de nuevo: no queda nada que enseñar. A medias, el enlace sigue ahí para repetirla.
        if (state == LinkImportState.Idle && finished) onDismiss() else finished = state is LinkImportState.Done
    }
    val close = {
        viewModel.reset()
        onDismiss()
    }
    SonoraSheet(onDismissRequest = close) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.link_import_title), style = MaterialTheme.typography.titleLarge)
            when (val current = state) {
                LinkImportState.Idle, is LinkImportState.Failed -> {
                    SonoraTextField(
                        value = link,
                        onValueChange = { link = it },
                        label = { Text(stringResource(R.string.link_import_hint)) },
                        singleLine = true,
                        isError = current is LinkImportState.Failed,
                        supportingText = (current as? LinkImportState.Failed)?.let { failed -> { Text(errorText(failed.reason)) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { if (link.isNotBlank()) viewModel.start(link) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PrimaryButton(onClick = { viewModel.start(link) }, enabled = link.isNotBlank()) {
                        Text(stringResource(R.string.link_import_action))
                    }
                }

                LinkImportState.Reading -> Progress(stringResource(R.string.link_import_reading), progress = null)

                is LinkImportState.Matching -> Progress(
                    stringResource(R.string.link_import_matching, current.done, current.total),
                    progress = current.done.toFloat() / current.total.coerceAtLeast(1),
                )

                is LinkImportState.Done -> {
                    Text(stringResource(R.string.link_import_done, current.name, current.matched, current.total))
                    if (current.moreLater) Hint(stringResource(R.string.link_import_more_later))
                    val actions = LocalTrackActions.current
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PrimaryButton(onClick = {
                            close()
                            onOpenPlaylist(current.playlistId)
                        }) { Text(stringResource(R.string.link_import_open)) }
                        SecondaryButton(onClick = {
                            actions.download(current.tracks)
                            close()
                        }) { Text(stringResource(R.string.link_import_download)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Progress(text: String, progress: Float?) {
    Text(text)
    if (progress == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    }
    Hint(stringResource(R.string.link_import_background))
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun errorText(reason: LinkImportError): String = stringResource(
    when (reason) {
        LinkImportError.UNSUPPORTED -> R.string.link_import_unsupported
        LinkImportError.OFFLINE -> R.string.link_import_offline
        LinkImportError.UNREADABLE -> R.string.link_import_unreadable
        LinkImportError.EMPTY -> R.string.link_import_empty
        LinkImportError.BUSY -> R.string.link_import_busy
    },
)
