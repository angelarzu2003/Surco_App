package dev.angel.sonora.feature.video

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.WatchedVideo
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.copiedText
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SonoraTextField
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.video.R as VideoR

/** Buscar por nombre o pegar un enlace (con el botón de pegar si el portapapeles tiene uno). */
@Composable
internal fun VideoSearch(
    state: VideoSearchState,
    watched: List<WatchedVideo>,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearHistory: () -> Unit,
    onBack: () -> Unit,
    onDownloaded: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val submit = {
        keyboard?.hide()
        onSearch()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SonoraTopBar(
            title = { TopBarTitle(stringResource(R.string.videos_title), fontWeight = FontWeight.SemiBold) },
            navigationIcon = {
                LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
            },
            actions = {
                LiquidIconButton(Icons.Rounded.VideoLibrary, stringResource(VideoR.string.videos_downloaded), onClick = onDownloaded)
            },
        )
        SonoraTextField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
            placeholder = { Text(stringResource(VideoR.string.videos_search_hint)) },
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
                    }) { Icon(Icons.Rounded.ContentPaste, stringResource(VideoR.string.videos_paste)) }
                } else {
                    IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Rounded.Close, stringResource(R.string.action_clear)) }
                }
            },
        )
        when {
            state.searching -> SkeletonVideoList()

            state.searchFailed -> EmptyState(
                icon = Icons.Rounded.WifiOff,
                title = stringResource(VideoR.string.videos_search_failed),
                message = stringResource(VideoR.string.videos_search_failed_desc),
                action = { PrimaryButton(onClick = submit) { Text(stringResource(R.string.action_retry)) } },
            )

            state.searched && state.results.isEmpty() ->
                EmptyState(
                    icon = Icons.Rounded.SearchOff,
                    title = stringResource(VideoR.string.videos_no_results),
                    message = stringResource(VideoR.string.videos_empty_message),
                )

            state.results.isEmpty() && watched.isNotEmpty() -> History(watched, onOpen, onRemove, onClearHistory)

            state.results.isEmpty() -> EmptyState(
                icon = Icons.Rounded.OndemandVideo,
                title = stringResource(VideoR.string.videos_empty_title),
                message = stringResource(VideoR.string.videos_empty_message),
            )

            else -> Results(state, onOpen, onLoadMore)
        }
    }
}

/** Resultados; al acercarse al final se piden los siguientes (como desplazarse en YouTube). */
@Composable
private fun Results(state: VideoSearchState, onOpen: (String) -> Unit, onLoadMore: () -> Unit) {
    val list = rememberLazyListState()
    // Se cuenta sin la fila de "cargando": al aparecer y quitarse cambiaba la cuenta, y sin conexión se pedía la página
    // siguiente una y otra vez.
    val nearEnd by remember(state.results.size) {
        derivedStateOf {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= state.results.size - LOAD_MORE_AHEAD
        }
    }
    LaunchedEffect(nearEnd, state.hasMore, state.results.size) {
        if (nearEnd && state.hasMore) onLoadMore()
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
        items(state.results, key = { it.id }) { video -> VideoRow(video, onClick = { onOpen(video.id) }) }
        if (state.loadingMore) {
            item(key = "more") {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
        item { Column(Modifier.navigationBarsPadding()) {} }
    }
}

/** "Seguir viendo": lo último que se vio, con la barrita de cuánto se vio y para quitarlo. */
@Composable
private fun History(watched: List<WatchedVideo>, onOpen: (String) -> Unit, onRemove: (String) -> Unit, onClear: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "header") {
            SectionHeader(stringResource(VideoR.string.videos_history)) {
                TextButton(onClick = onClear) { Text(stringResource(VideoR.string.videos_history_clear)) }
            }
        }
        items(watched, key = { "h_${it.video.id}" }) { entry ->
            VideoRow(
                video = entry.video,
                onClick = { onOpen(entry.video.id) },
                progress = entry.progress,
                onRemove = { onRemove(entry.video.id) },
            )
        }
        item { Column(Modifier.navigationBarsPadding()) {} }
    }
}

private const val LOAD_MORE_AHEAD = 4

private fun clipboardText(context: Context): String? =
    context.getSystemService(ClipboardManager::class.java)?.copiedText()?.trim()?.takeIf { it.isNotEmpty() }
