package dev.angel.sonora.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

/** "Restaurar nombres originales": el nombre de ahora (tachado) y el del archivo; se elige cuáles vuelven. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NameRestoreSheet(onDismiss: () -> Unit, viewModel: NameRestoreViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.load() }
    val chosen = state.proposals.count { it.selected }
    SonoraSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(SettingsR.string.restore_names_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
            )
            Text(
                stringResource(SettingsR.string.restore_names_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
            )
            Text(
                statusOf(state),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp),
            )
            if (state.proposals.isNotEmpty()) {
                val all = chosen == state.proposals.size
                TextButton(onClick = { viewModel.selectAll(!all) }, modifier = Modifier.padding(horizontal = Dimens.ScreenPadding)) {
                    Text(stringResource(if (all) SettingsR.string.restore_names_uncheck else SettingsR.string.restore_names_check))
                }
            }
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(state.proposals, key = { it.track.id.value }) { proposal ->
                    ProposalRow(proposal) { viewModel.toggle(proposal.track.id) }
                }
            }
            if (chosen > 0) {
                PrimaryButton(
                    onClick = viewModel::restore,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
                ) { Text(stringResource(SettingsR.string.restore_names_apply, chosen)) }
            }
        }
    }
}

@Composable
private fun statusOf(state: NameRestoreState): String = when {
    state.loading || state.restoring -> stringResource(SettingsR.string.restore_names_loading)
    state.restored != null -> pluralStringResource(SettingsR.plurals.restore_names_done, state.restored, state.restored)
    state.proposals.isEmpty() -> stringResource(SettingsR.string.restore_names_empty)
    else -> pluralStringResource(SettingsR.plurals.restore_names_found, state.proposals.size, state.proposals.size)
}
