package dev.angel.sonora.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.ArtworkFixer
import dev.angel.sonora.core.domain.repository.ArtworkLookup
import dev.angel.sonora.core.domain.repository.ArtworkSearch
import dev.angel.sonora.core.domain.repository.SongMatch
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SkeletonTrackList
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.component.SonoraTextField
import dev.angel.sonora.core.ui.theme.Dimens
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Resultados de "Elegir carátula": null mientras busca. */
sealed interface PickerState {
    data object Idle : PickerState

    data object Searching : PickerState

    /** [notDownloaded]: la imagen que se acaba de elegir no se pudo bajar; siguen las demás para tocar otra. */
    data class Results(val matches: List<SongMatch>, val notDownloaded: Boolean = false) : PickerState

    data object Failed : PickerState

    /** Se eligió y ya quedó ligada. */
    data object Chosen : PickerState
}

@HiltViewModel
class ArtworkPickerViewModel @Inject constructor(private val search: ArtworkSearch, private val fixer: ArtworkFixer) :
    ViewModel(screenScope()) {
    private val _state = MutableStateFlow<PickerState>(PickerState.Idle)
    val state: StateFlow<PickerState> = _state.asStateFlow()
    private var job: Job? = null

    fun search(text: String) {
        if (text.isBlank()) return
        job?.cancel()
        _state.value = PickerState.Searching
        job = viewModelScope.launch {
            _state.value = try {
                PickerState.Results(search.candidates(text, MAX_RESULTS))
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.LIBRARY_ARTWORK, e)
                PickerState.Failed
            }
        }
    }

    /** Si no se puede bajar, quedan los resultados con el aviso: antes la hoja se cerraba sin decir nada. */
    fun choose(track: Track, match: SongMatch) {
        val results = _state.value as? PickerState.Results ?: return
        _state.value = PickerState.Searching
        viewModelScope.launch {
            val lookup = nullOnFault(ErrorCode.LIBRARY_ARTWORK) { fixer.choose(track, match) }
            _state.value = if (lookup == ArtworkLookup.FOUND) PickerState.Chosen else results.copy(notDownloaded = true)
        }
    }

    private companion object {
        const val MAX_RESULTS = 15
    }
}

/**
 * "Elegir carátula": cuando no se encuentra sola (ni por el nombre ni por el sonido), se busca escribiendo cómo se
 * llama, se ven los resultados con su portada y se toca el correcto: se liga su portada y se le pone ese nombre.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtworkPickerSheet(track: Track, onDone: (chosen: Boolean) -> Unit, viewModel: ArtworkPickerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf(listOf(track.artist, track.title).filter { it.isNotBlank() }.joinToString(" ")) }
    LaunchedEffect(Unit) { viewModel.search(text) }
    LaunchedEffect(state) { if (state == PickerState.Chosen) onDone(true) }
    SonoraSheet(onDismissRequest = { onDone(false) }) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp).navigationBarsPadding()) {
            Text(
                stringResource(R.string.artwork_picker_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SonoraTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.artwork_picker_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { viewModel.search(text) }),
                    modifier = Modifier.weight(1f),
                )
                PrimaryButton(onClick = { viewModel.search(text) }, enabled = text.isNotBlank()) {
                    Text(stringResource(R.string.action_search))
                }
            }
            when (val current = state) {
                PickerState.Idle, PickerState.Searching, PickerState.Chosen -> SkeletonTrackList(rows = 5)

                PickerState.Failed -> Note(stringResource(R.string.artwork_picker_failed))

                is PickerState.Results -> if (current.matches.isEmpty()) {
                    Note(stringResource(R.string.artwork_picker_empty))
                } else {
                    if (current.notDownloaded) Note(stringResource(R.string.artwork_picker_not_downloaded))
                    LazyColumn(Modifier.heightIn(max = RESULTS_MAX_HEIGHT)) {
                        items(current.matches, key = { "${it.artworkUrl}|${it.title}|${it.artist}" }) { match ->
                            MatchRow(match) { viewModel.choose(track, match) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchRow(match: SongMatch, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            model = match.artworkUrl,
            contentDescription = null,
            shape = RoundedCornerShape(Dimens.RowArtworkCorner),
            modifier = Modifier.size(Dimens.RowArtwork),
        )
        Spacer(Modifier.width(Dimens.ItemSpacing))
        Column(Modifier.weight(1f)) {
            Text(match.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(match.artist, match.album).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 24.dp),
    )
}

private val RESULTS_MAX_HEIGHT = 480.dp
