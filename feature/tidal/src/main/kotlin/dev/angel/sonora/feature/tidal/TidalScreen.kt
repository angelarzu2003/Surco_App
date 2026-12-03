package dev.angel.sonora.feature.tidal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.tidal.R as TidalR

@Composable
internal fun TidalScreen(viewModel: TidalViewModel, onLogin: () -> Unit, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        SonoraTopBar(
            title = { TopBarTitle("TIDAL", fontWeight = FontWeight.SemiBold) },
            navigationIcon = {
                LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
            },
            actions = {
                if (state.loggedIn == true) {
                    LiquidIconButton(
                        Icons.AutoMirrored.Rounded.Logout,
                        stringResource(TidalR.string.tidal_logout),
                        onClick = viewModel::logout,
                    )
                }
            },
        )
        when {
            !state.available -> EmptyState(
                icon = Icons.Rounded.CloudOff,
                title = stringResource(TidalR.string.tidal_unavailable),
                message = stringResource(TidalR.string.tidal_unavailable_desc),
            )

            state.loggedIn == null -> Busy()

            state.loggedIn == false -> TidalLogin(state.loginFailed, onLogin)

            else -> TidalHome(state, viewModel)
        }
    }
}

@Composable
private fun Busy() {
    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun TidalLogin(failed: Boolean, onLogin: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(Dimens.ScreenPadding), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(TidalR.string.tidal_login_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(TidalR.string.tidal_login_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (failed) Text(stringResource(TidalR.string.tidal_login_failed), color = MaterialTheme.colorScheme.error)
        Button(onClick = onLogin) { Text(stringResource(TidalR.string.tidal_login)) }
    }
}

@Composable
private fun TidalHome(state: TidalUiState, viewModel: TidalViewModel) {
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            placeholder = { Text(stringResource(TidalR.string.tidal_search)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focus.clearFocus()
                viewModel.search()
            }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
        )
        Box(Modifier.weight(1f)) {
            when {
                state.searching -> Busy()

                state.searchFailed -> EmptyState(
                    icon = Icons.Rounded.CloudOff,
                    title = stringResource(TidalR.string.tidal_search_failed),
                    message = stringResource(TidalR.string.tidal_search_failed_desc),
                )

                state.results?.isEmpty() == true -> EmptyState(
                    icon = Icons.Rounded.Search,
                    title = stringResource(TidalR.string.tidal_no_results),
                    message = "",
                )

                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(state.results.orEmpty(), key = { it.id }) { TidalRow(it, it.id == state.current?.id) { viewModel.play(it) } }
                }
            }
        }
        state.current?.let { TidalBar(it, viewModel, Modifier.navigationBarsPadding()) }
    }
}

@Composable
private fun TidalRow(track: TidalTrack, current: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(track.artworkUrl, contentDescription = null, modifier = Modifier.size(Dimens.RowArtwork))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                joinSubtitle(track.artist, track.durationMs.takeIf { it > 0 }?.let(::formatDuration)).orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
