package dev.angel.sonora.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

private const val PERCENT = 100
private val LINE_BREAK = System.lineSeparator()

/**
 * "Limpiar nombres de canciones": mientras busca en internet va mostrando lo que encuentra (antes → después); se
 * desmarca lo que no convenza y "Aplicar" lo guarda en Surco.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NameCleanupSheet(onDismiss: () -> Unit, viewModel: NameCleanupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SonoraSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(SettingsR.string.names_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
            )
            Text(
                stringResource(SettingsR.string.names_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
            )
            Status(state)
            var showMissing by rememberSaveable { mutableStateOf(false) }
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(state.proposals, key = { it.track.id.value }) { proposal ->
                    ProposalRow(proposal) { viewModel.toggle(proposal.track.id) }
                }
                // Las que no se pudieron identificar: para corregirlas a mano con "Editar datos".
                if (!state.searching && state.notFound.isNotEmpty()) {
                    item(key = "missing") {
                        Text(
                            stringResource(
                                if (showMissing) SettingsR.string.names_missing_hide else SettingsR.string.names_missing,
                                state.notFound.size,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().clickable { showMissing = !showMissing }
                                .padding(horizontal = Dimens.ScreenPadding, vertical = 12.dp),
                        )
                    }
                    if (showMissing) {
                        items(state.notFound, key = { "m" + it.id.value }) { track ->
                            Text(
                                "${track.title} · ${artistOrUnknown(track.artist)}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
            val chosen = state.proposals.count { it.selected }
            if (chosen > 0) {
                PrimaryButton(
                    onClick = viewModel::apply,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
                ) { Text(stringResource(SettingsR.string.names_apply, chosen)) }
            }
        }
    }
}

@Composable
private fun Status(state: NameCleanupState) {
    val text = when {
        state.applied != null -> pluralStringResource(SettingsR.plurals.names_done, state.applied, state.applied)

        state.total == 0 && !state.searching -> stringResource(SettingsR.string.names_none)

        state.searching -> stringResource(SettingsR.string.names_searching, state.checked, state.total, state.identified)

        else -> {
            val percent = state.identified * PERCENT / state.total
            val result = stringResource(SettingsR.string.names_result, state.identified, state.total, percent)
            val fixable = if (state.proposals.isNotEmpty()) {
                pluralStringResource(
                    SettingsR.plurals.names_found,
                    state.proposals.size,
                    state.proposals.size,
                )
            } else {
                null
            }
            listOfNotNull(result, fixable).joinToString(LINE_BREAK)
        }
    }
    Column(Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
        if (state.searching && state.total > 0) {
            LinearProgressIndicator(
                progress = { state.checked.toFloat() / state.total },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
    }
}

/** Antes (tachado, pequeño) → después; la casilla dice si se aplica. */
@Composable
internal fun ProposalRow(proposal: NameProposal, onToggle: () -> Unit) {
    ListItem(
        headlineContent = {
            Text("${proposal.title} · ${artistOrUnknown(proposal.artist)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = {
            Text(
                "${proposal.track.title} · ${artistOrUnknown(proposal.track.artist)}",
                style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.LineThrough),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = { Checkbox(checked = proposal.selected, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = proposal.selected, role = Role.Checkbox, onValueChange = { onToggle() }),
    )
}
