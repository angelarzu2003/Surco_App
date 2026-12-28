package dev.angel.sonora.feature.video

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.copiedText
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraTextField
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.video.R as VideoR

/** El campo de arriba: un nombre busca y un enlace abre su video (con el botón de pegar si está vacío). */
@Composable
internal fun VideoSearchField(query: String, onQueryChange: (String) -> Unit, onSearch: () -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val submit = {
        // Quita también el cursor: si no, al volver de un video salía el teclado encima del chiquito.
        focus.clearFocus()
        onSearch()
    }
    SonoraTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp),
        placeholder = { Text(stringResource(VideoR.string.videos_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit() }),
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isEmpty()) {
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
}

/** Lo que salió al buscar, o por qué no salió nada. */
@Composable
internal fun VideoResults(state: VideoSearchState, onRetry: () -> Unit, onLoadMore: () -> Unit, onOpen: (String) -> Unit) {
    when {
        state.searching -> SkeletonVideoList()

        state.searchFailed -> EmptyState(
            icon = Icons.Rounded.WifiOff,
            title = stringResource(VideoR.string.videos_search_failed),
            message = stringResource(VideoR.string.videos_search_failed_desc),
            action = { PrimaryButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) } },
        )

        state.searched && state.results.isEmpty() -> EmptyState(
            icon = Icons.Rounded.SearchOff,
            title = stringResource(VideoR.string.videos_no_results),
            message = stringResource(VideoR.string.videos_empty_message),
        )

        else -> Results(state, onOpen, onLoadMore)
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
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp)) {
        items(state.results, key = { it.id }) { video -> VideoRow(video, onClick = { onOpen(video.id) }) }
        if (state.loadingMore) {
            item(key = "more") {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
}

private const val LOAD_MORE_AHEAD = 4

private fun clipboardText(context: Context): String? =
    context.getSystemService(ClipboardManager::class.java)?.copiedText()?.trim()?.takeIf { it.isNotEmpty() }
