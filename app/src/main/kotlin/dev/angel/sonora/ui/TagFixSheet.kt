package dev.angel.sonora.ui

import android.app.Activity
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.InvalidTagKeyException
import dev.angel.sonora.core.domain.model.TagIdentification
import dev.angel.sonora.core.domain.model.TagSuggestion
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.UnsupportedFormatException
import dev.angel.sonora.core.domain.recommendation.AudioFingerprinter
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.streaming.TagLookup
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.joinSubtitle
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface TagFixState {
    data object Listening : TagFixState

    data class Identified(val result: TagIdentification) : TagFixState

    data object Applying : TagFixState

    data object Done : TagFixState
}

/** "Corregir etiquetas" (extra del plan): huella acústica → AcoustID → etiquetas en el archivo. */
@HiltViewModel
class TagFixViewModel @Inject constructor(
    private val fingerprinter: AudioFingerprinter,
    private val lookup: TagLookup,
    private val scanner: LibraryScanner,
) : ViewModel(screenScope()) {

    private val _state = MutableStateFlow<TagFixState>(TagFixState.Listening)
    val state: StateFlow<TagFixState> = _state.asStateFlow()

    fun identify(track: Track) {
        _state.value = TagFixState.Listening
        viewModelScope.launch { _state.value = TagFixState.Identified(identification(track)) }
    }

    private suspend fun identification(track: Track): TagIdentification = try {
        if (lookup.available()) {
            val found = lookup.lookup(fingerprinter.fingerprint(track))
            if (found.isEmpty()) TagIdentification.NotFound else TagIdentification.Found(found)
        } else {
            TagIdentification.NeedsKey
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: InvalidTagKeyException) {
        TagIdentification.InvalidKey
    } catch (_: UnsupportedFormatException) {
        TagIdentification.UnsupportedFormat
    } catch (
        // Sin red, sin permiso, tarjeta fuera, un archivo que el motor no entiende: se explica en la hoja, no cierra la app.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.LIBRARY_RECOGNITION, e)
        TagIdentification.Failed(e.message.orEmpty())
    }

    /** Con el permiso ya concedido; luego reescanea para que la biblioteca muestre lo nuevo. */
    fun apply(track: Track, tags: TagSuggestion) {
        _state.value = TagFixState.Applying
        viewModelScope.launch {
            _state.value = try {
                fingerprinter.writeTags(track, tags)
                scanner.scan()
                TagFixState.Done
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.LIBRARY_TAGS, e)
                TagFixState.Identified(TagIdentification.Failed(e.message.orEmpty()))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagFixSheet(track: Track, onDismiss: () -> Unit, viewModel: TagFixViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var chosen by remember(track.id) { mutableStateOf<TagSuggestion?>(null) }
    LaunchedEffect(track.id) { viewModel.identify(track) }
    // Android 11+: el sistema pregunta si Sonora puede modificar este archivo (es de otra app o de la cámara).
    val askWrite = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val tags = chosen
        if (result.resultCode == Activity.RESULT_OK && tags != null) viewModel.apply(track, tags)
    }
    val context = LocalContext.current

    SonoraSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.tags_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Note(stringResource(R.string.tags_current, track.title, artistOrUnknown(track.artist)))
            when (val current = state) {
                TagFixState.Listening -> Busy(stringResource(R.string.tags_listening))

                TagFixState.Applying -> Busy(stringResource(R.string.tags_applying))

                TagFixState.Done -> Note(stringResource(R.string.tags_done))

                is TagFixState.Identified -> when (val result = current.result) {
                    TagIdentification.NeedsKey -> Note(stringResource(R.string.tags_needs_key))

                    TagIdentification.InvalidKey -> Note(stringResource(R.string.tags_invalid_key))

                    TagIdentification.NotFound -> Note(stringResource(R.string.tags_not_found))

                    TagIdentification.UnsupportedFormat -> Note(stringResource(R.string.tags_unsupported))

                    is TagIdentification.Failed -> Note(stringResource(R.string.tags_failed, result.reason))

                    is TagIdentification.Found -> {
                        result.suggestions.forEach { suggestion -> SuggestionRow(suggestion, suggestion == chosen) { chosen = suggestion } }
                        PrimaryButton(
                            enabled = chosen != null,
                            onClick = {
                                val tags = chosen ?: return@PrimaryButton
                                // En una carpeta elegida el permiso ya se dio al elegirla; Android solo pregunta por MediaStore.
                                val inChosenFolder = DocumentsContract.isDocumentUri(context, track.uri.toUri())
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !inChosenFolder) {
                                    val request = MediaStore.createWriteRequest(context.contentResolver, listOf(track.uri.toUri()))
                                    askWrite.launch(IntentSenderRequest.Builder(request.intentSender).build())
                                } else {
                                    viewModel.apply(track, tags)
                                }
                            },
                            modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth(),
                        ) { Text(stringResource(R.string.tags_apply)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(suggestion: TagSuggestion, selected: Boolean, onSelect: () -> Unit) {
    ListItem(
        headlineContent = { Text(suggestion.title) },
        supportingContent = {
            Text(
                joinSubtitle(
                    suggestion.artist,
                    suggestion.album,
                    stringResource(R.string.tags_match, (suggestion.score * PERCENT).roundToInt()),
                ),
            )
        },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
    )
}

@Composable
private fun Busy(text: String) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Text(text, modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp).clickable(enabled = false) {},
    )
}

private const val PERCENT = 100
