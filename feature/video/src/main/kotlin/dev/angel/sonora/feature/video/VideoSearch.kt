package dev.angel.sonora.feature.video

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraTextField
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.theme.Dimens

/** Buscar por nombre o pegar un enlace (con el botón de pegar si el portapapeles tiene uno). */
@Composable
internal fun VideoSearch(
    state: VideoUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val submit = {
        keyboard?.hide()
        onSearch()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SonoraTopBar(
            title = { Text(stringResource(R.string.videos_title), fontWeight = FontWeight.SemiBold) },
            navigationIcon = {
                LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
            },
        )
        SonoraTextField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
            placeholder = { Text(stringResource(R.string.videos_search_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            trailingIcon = {
                if (state.query.isEmpty()) {
                    IconButton(onClick = {
                        clipboardText(context)?.let {
                            onQueryChange(it)
                            submit()
                        }
                    }) { Icon(Icons.Rounded.ContentPaste, stringResource(R.string.videos_paste)) }
                } else {
                    IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Rounded.Close, stringResource(R.string.action_clear)) }
                }
            },
        )
        when {
            state.searching -> SkeletonVideoList()

            state.searchFailed -> EmptyState(
                icon = Icons.Rounded.WifiOff,
                title = stringResource(R.string.videos_search_failed),
                message = stringResource(R.string.videos_search_failed_desc),
                action = { PrimaryButton(onClick = submit) { Text(stringResource(R.string.action_retry)) } },
            )

            state.searched && state.results.isEmpty() ->
                EmptyState(
                    icon = Icons.Rounded.SearchOff,
                    title = stringResource(R.string.videos_no_results),
                    message = stringResource(R.string.videos_empty_message),
                )

            state.results.isEmpty() -> EmptyState(
                icon = Icons.Rounded.OndemandVideo,
                title = stringResource(R.string.videos_empty_title),
                message = stringResource(R.string.videos_empty_message),
            )

            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(state.results, key = { it.id }) { video -> VideoRow(video, onClick = { onOpen(video.id) }) }
                item { Column(Modifier.navigationBarsPadding()) {} }
            }
        }
    }
}

private fun clipboardText(context: Context): String? = context.getSystemService(ClipboardManager::class.java)
    ?.primaryClip
    ?.takeIf { it.itemCount > 0 }
    ?.getItemAt(0)
    ?.coerceToText(context)
    ?.toString()
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
