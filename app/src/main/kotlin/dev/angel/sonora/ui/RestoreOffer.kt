package dev.angel.sonora.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.repository.BackupSummary
import dev.angel.sonora.core.domain.repository.LibraryBackup
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.folders.rememberPhoneAccessRequest
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** En qué va la primera vez: pedir acceso a la música y ofrecer un respaldo. */
sealed interface FirstRunStep {
    data object Hidden : FirstRunStep

    /** Pedir el permiso de Android para ver la música de todas las carpetas. */
    data object AskAccess : FirstRunStep

    data object Offer : FirstRunStep

    /** El respaldo trae canciones del teléfono y sin acceso no se pueden enlazar. */
    data class NeedsAccess(val source: String, val phoneSongs: Int) : FirstRunStep

    data object Working : FirstRunStep
}

sealed interface RestoreResult {
    data class Done(val summary: BackupSummary) : RestoreResult

    data object Failed : RestoreResult
}

/**
 * Al entrar por primera vez pide acceso a la música y, si la app está vacía, ofrece recuperar un respaldo; cada cosa una
 * sola vez. Android no deja a una instalación nueva buscar el respaldo por su cuenta (el permiso de música no incluye
 * otros archivos), así que se abre el selector en la carpeta donde se guardó. Quien ya tiene datos no ve la oferta.
 */
@HiltViewModel
class FirstRunViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val scanner: LibraryScanner,
    private val backup: LibraryBackup,
) : ViewModel() {

    private val _step = MutableStateFlow<FirstRunStep>(FirstRunStep.Hidden)
    val step: StateFlow<FirstRunStep> = _step.asStateFlow()

    private val _result = MutableStateFlow<RestoreResult?>(null)
    val result: StateFlow<RestoreResult?> = _result.asStateFlow()

    init {
        viewModelScope.launch {
            if (!settings.settings.first().phoneAccessAsked && !scanner.phoneAccess.value) {
                _step.value = FirstRunStep.AskAccess
            } else {
                offerRestore()
            }
        }
    }

    /** Dijera lo que dijera: sin permiso, Biblioteca → Carpetas explica cómo darlo después. */
    fun onAccessAnswered() {
        _step.value = FirstRunStep.Hidden
        viewModelScope.launch {
            settings.setPhoneAccessAsked()
            scanner.scan()
            offerRestore()
        }
    }

    private suspend fun offerRestore() {
        if (settings.settings.first().restoreOffered) return
        val hasData =
            library.observeTracks(TrackFilter.Liked).first().isNotEmpty() || playlists.observePlaylists().first().isNotEmpty()
        if (hasData) settings.setRestoreOffered() else _step.value = FirstRunStep.Offer
    }

    /** Cancelar el selector no cierra la oferta: sigue la pregunta y se puede elegir "Empezar de cero". */
    fun onFilePicked(source: String?) {
        source ?: return
        viewModelScope.launch {
            val preview = try {
                backup.inspect(source)
            } catch (
                @Suppress("SwallowedException") e: IOException,
            ) {
                _result.value = RestoreResult.Failed
                return@launch
            }
            if (preview.phoneSongs > 0 && !scanner.phoneAccess.value) {
                _step.value = FirstRunStep.NeedsAccess(source, preview.phoneSongs)
            } else {
                restore(source)
            }
        }
    }

    /** La música se lee antes de importar: si no, sus canciones contarían como no encontradas. */
    fun onRestoreAccessAnswered(source: String) {
        viewModelScope.launch { restore(source) }
    }

    fun restoreWithoutAccess(source: String) {
        viewModelScope.launch { restore(source) }
    }

    fun skipRestore() {
        _step.value = FirstRunStep.Hidden
        viewModelScope.launch { settings.setRestoreOffered() }
    }

    fun onResultShown() {
        _result.value = null
    }

    private suspend fun restore(source: String) {
        _step.value = FirstRunStep.Working
        try {
            scanner.scan()
            _result.value = RestoreResult.Done(backup.import(source))
            settings.setRestoreOffered()
            _step.value = FirstRunStep.Hidden
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            _result.value = RestoreResult.Failed
            _step.value = FirstRunStep.Offer
        }
    }
}

/** Abre en Descargas/Sonora, donde "Guardar respaldo" deja el archivo. */
private class OpenBackupFile : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, BACKUP_FOLDER_HINT.toUri())
}

private const val BACKUP_FOLDER_HINT = "content://com.android.externalstorage.documents/document/primary%3ADownload%2FSonora"
private val BACKUP_TYPES = arrayOf("application/json", "text/plain", "application/octet-stream")

@Composable
fun FirstRun(viewModel: FirstRunViewModel = hiltViewModel()) {
    val step by viewModel.step.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    val messenger = LocalMessenger.current
    val resources = LocalResources.current
    LaunchedEffect(result) {
        val shown = result ?: return@LaunchedEffect
        messenger.show(
            when (shown) {
                RestoreResult.Failed -> resources.getString(R.string.backup_failed)
                is RestoreResult.Done -> with(shown.summary) { resources.getString(R.string.backup_imported, likes, playlists, missing) }
            },
        )
        viewModel.onResultShown()
    }
    val pickFile = rememberLauncherForActivityResult(OpenBackupFile()) { uri -> viewModel.onFilePicked(uri?.toString()) }
    when (val current = step) {
        FirstRunStep.Hidden, FirstRunStep.Working -> Unit

        FirstRunStep.AskAccess -> {
            val ask = rememberPhoneAccessRequest(viewModel::onAccessAnswered)
            LaunchedEffect(Unit) { ask() }
        }

        FirstRunStep.Offer -> SonoraDialog(
            onDismissRequest = viewModel::skipRestore,
            title = { Text(stringResource(R.string.restore_offer_title)) },
            text = { Text(stringResource(R.string.restore_offer_message)) },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        pickFile.launch(BACKUP_TYPES)
                    } catch (
                        // Teléfonos sin selector de documentos: no hay nada que abrir.
                        @Suppress("SwallowedException") e: ActivityNotFoundException,
                    ) {
                        viewModel.skipRestore()
                    }
                }) { Text(stringResource(R.string.restore_offer_choose)) }
            },
            dismissButton = { TextButton(onClick = viewModel::skipRestore) { Text(stringResource(R.string.restore_offer_skip)) } },
        )

        is FirstRunStep.NeedsAccess -> {
            val ask = rememberPhoneAccessRequest { viewModel.onRestoreAccessAnswered(current.source) }
            SonoraDialog(
                onDismissRequest = { viewModel.restoreWithoutAccess(current.source) },
                title = { Text(stringResource(R.string.restore_folder_title)) },
                text = { Text(pluralStringResource(R.plurals.restore_folder_message, current.phoneSongs, current.phoneSongs)) },
                confirmButton = { TextButton(onClick = ask) { Text(stringResource(R.string.restore_folder_choose)) } },
                dismissButton = {
                    TextButton(onClick = { viewModel.restoreWithoutAccess(current.source) }) {
                        Text(stringResource(R.string.restore_folder_skip))
                    }
                },
            )
        }
    }
}
