package dev.angel.sonora.core.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.ListSearch
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.liquidGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Buscar dentro de una lista abierta: [query] es lo escrito y null, cerrada. Sobrevive a girar la pantalla. */
@Stable
class SearchInListState internal constructor(text: MutableState<String?>) {
    var query: String? by text
    val isOpen: Boolean get() = query != null

    /** Ya hay algo escrito: se ven los resultados en lugar de la lista. */
    val isSearching: Boolean get() = !query.isNullOrBlank()

    fun open() {
        query = ""
    }

    fun close() {
        query = null
    }
}

/** Con la búsqueda abierta, "atrás" la cierra en vez de salir de la lista. */
@Composable
fun rememberSearchInList(): SearchInListState {
    val text = rememberSaveable { mutableStateOf<String?>(null) }
    val state = remember(text) { SearchInListState(text) }
    BackHandler(enabled = state.isOpen, onBack = state::close)
    return state
}

@Composable
fun SearchInListButton(state: SearchInListState) {
    LiquidIconButton(Icons.Rounded.Search, stringResource(R.string.search_in_list), onClick = state::open)
}

/** El campo ocupa el lugar del título, igual que en la pantalla de búsqueda. */
@Composable
fun SearchInListField(state: SearchInListState) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        value = state.query.orEmpty(),
        onValueChange = { state.query = it },
        placeholder = { Text(stringResource(R.string.search_in_list), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        trailingIcon = {
            if (!state.query.isNullOrEmpty()) {
                IconButton(onClick = { state.query = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.action_clear)) }
            }
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().padding(end = 12.dp).liquidGlass(CircleShape).focusRequester(focus),
    )
}

/** Las canciones de [tracks] que coinciden. [onPlay] y [onMore] reciben su lugar en la lista completa: suena toda desde ahí. */
@Composable
fun FoundInList(tracks: List<Track>, query: String, onPlay: (Int) -> Unit, onMore: (Int) -> Unit, modifier: Modifier = Modifier) {
    val search = remember(tracks) { ListSearch(tracks) }
    // null mientras se busca la primera vez: así no parpadea "no hay".
    val found by produceState<List<Int>?>(null, search, query) {
        value = withContext(Dispatchers.Default) { search.find(query) }
    }
    val shown = found ?: return
    if (shown.isEmpty()) {
        Text(
            stringResource(R.string.search_in_list_none, query.trim()),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = modifier.fillMaxWidth().padding(32.dp),
        )
        return
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp)) {
        // Si la lista cambia mientras se busca, los lugares viejos pueden no existir ya.
        items(shown.filter { it in tracks.indices }, key = { it }) { index ->
            TrackRow(track = tracks[index], onClick = { onPlay(index) }, onMoreClick = { onMore(index) })
        }
    }
}
