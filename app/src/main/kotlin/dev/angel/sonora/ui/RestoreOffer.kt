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
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.repository.BackupSummary
import dev.angel.sonora.core.domain.repository.LibraryBackup
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SavedUserData
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.folders.rememberFilesAccessRequest
import dev.angel.sonora.core.ui.folders.rememberPhoneAccessRequest
import dev.angel.sonora.core.ui.format.backupImportedText
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** En qué va la primera vez: la carpeta Sonora, el acceso a la música, recuperar datos y dónde van las descargas. */
sealed interface FirstRunStep {
    data object Hidden : FirstRunStep

    /** Explicar y pedir "Acceso a todos los archivos" para la carpeta Sonora (ADR 0029). */
    data object AskFiles : FirstRunStep

    /** Pedir el permiso de Android para ver la música de todas las carpetas. */
    data object AskAccess : FirstRunStep

    /**
     * "Usar datos de usuario guardados": la carpeta Sonora tiene datos de una instalación anterior, o de esta si su
     * biblioteca se dañó ([lost]).
     */
    data class OfferSaved(val saved: SavedUserData, val lost: Boolean = false) : FirstRunStep

    /** Elegir un respaldo a mano. */
    data class Offer(val lost: Boolean = false) : FirstRunStep

    /** El respaldo trae canciones del teléfono y sin acceso no se pueden enlazar. */
    data class NeedsAccess(val source: String, val phoneSongs: Int) : FirstRunStep

    data object Working : FirstRunStep
}

sealed interface RestoreResult {
    data class Done(val summary: BackupSummary) : RestoreResult

    data object Failed : RestoreResult
}

/**
 * Al entrar por primera vez, cada cosa una sola vez y en este orden: acceso a la carpeta Sonora, acceso a la música
 * y recuperar datos si la app está vacía. Con datos en la carpeta Sonora se ofrecen esos;
 * si no, el respaldo manual (se abre el selector en la carpeta donde se guardó). Quien ya tiene datos no ve la oferta,
 * salvo que su biblioteca se haya dañado: entonces se vuelve a ofrecer antes de empezar de cero.
 */
@HiltViewModel
class FirstRunViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val scanner: LibraryScanner,
    private val backup: LibraryBackup,
    private val folder: UserDataFolder,
    private val problems: ProblemLog,
) : ViewModel(screenScope()) {

    private val _step = MutableStateFlow<FirstRunStep>(FirstRunStep.Hidden)
    val step: StateFlow<FirstRunStep> = _step.asStateFlow()

    private val _result = MutableStateFlow<RestoreResult?>(null)
    val result: StateFlow<RestoreResult?> = _result.asStateFlow()

    init {
        viewModelScope.launch { next() }
    }

    /** El siguiente paso pendiente según lo ya respondido (cada respuesta se guarda en los ajustes). */
    private suspend fun next() {
        val current = settings.settings.first()
        _step.value = when {
            !current.dataFolderAsked && !folder.hasAccess -> FirstRunStep.AskFiles
            !current.phoneAccessAsked && !scanner.phoneAccess.value -> FirstRunStep.AskAccess
            folder.libraryLost() -> offer(lost = true)
            !current.restoreOffered -> restoreStep() ?: return next()
            else -> FirstRunStep.Hidden
        }
    }

    private suspend fun offer(lost: Boolean): FirstRunStep =
        folder.saved()?.let { FirstRunStep.OfferSaved(it, lost) } ?: FirstRunStep.Offer(lost)

    /** null si no hay nada que ofrecer (la app ya tiene datos). */
    private suspend fun restoreStep(): FirstRunStep? {
        val hasData =
            library.observeTracks(TrackFilter.Liked).first().isNotEmpty() || playlists.observePlaylists().first().isNotEmpty()
        // Si la app se cerró a media recuperación, lo que hay no es todo: se vuelve a ofrecer. Antes se daba por bueno y se
        // guardaba encima de la copia completa.
        if (hasData && !folder.restoring) {
            decided()
            return null
        }
        return offer(lost = false)
    }

    /** Ya se decidió qué pasa con los datos: desde aquí la carpeta Sonora guarda los de esta instalación. */
    private suspend fun decided() {
        folder.restoring = false
        folder.forgetLoss()
        settings.setRestoreOffered()
        // Sin espacio o sin permiso al final: el guardado automático lo intenta en el próximo cambio.
        orNoted(ErrorCode.DATA_SAVE) { folder.save() }
    }

    /** Lo que da [block]; si falla queda anotado y da null: aquí un error no puede dejar la primera pantalla a medias. */
    private suspend fun <T> orNoted(what: ErrorCode, detail: String? = null, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        problems.record(what, e, detail)
        null
    }

    /** Dijera lo que dijera: sin permiso todo sigue como antes y se puede dar después. */
    fun onFilesAnswered() {
        _step.value = FirstRunStep.Hidden
        viewModelScope.launch {
            settings.setDataFolderAsked()
            next()
        }
    }

    /** Dijera lo que dijera: sin permiso, Biblioteca → Carpetas explica cómo darlo después. */
    fun onAccessAnswered() {
        _step.value = FirstRunStep.Hidden
        viewModelScope.launch {
            settings.setPhoneAccessAsked()
            scanner.scan()
            next()
        }
    }

    /** "Usar datos existentes". */
    fun useSaved() {
        viewModelScope.launch { recover("de la carpeta") { folder.restore() } }
    }

    /** "No, iniciar desde 0": lo guardado se aparta (no se borra) y la carpeta empieza con esta instalación. */
    fun startFresh() {
        _step.value = FirstRunStep.Hidden
        viewModelScope.launch {
            // Si no se pudo apartar se escribe encima; la copia del día queda en anteriores/.
            orNoted(ErrorCode.DATA_SAVE, "apartar los de antes") { folder.setAside() }
            decided()
            next()
        }
    }

    /** Cancelar el selector no cierra la oferta: sigue la pregunta y se puede elegir "Empezar de cero". */
    fun onFilePicked(source: String?) {
        source ?: return
        viewModelScope.launch {
            val preview = orNoted(ErrorCode.DATA_READ, "el archivo elegido") { backup.inspect(source) }
            if (preview == null) {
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

    fun onRestoreAccessAnswered(source: String) {
        viewModelScope.launch { restore(source) }
    }

    fun restoreWithoutAccess(source: String) {
        viewModelScope.launch { restore(source) }
    }

    fun skipRestore() {
        _step.value = FirstRunStep.Hidden
        viewModelScope.launch {
            decided()
            next()
        }
    }

    fun onResultShown() {
        _result.value = null
    }

    private suspend fun restore(source: String) = recover { backup.import(source) }

    /** La música se lee antes de recuperar: si no, las canciones del teléfono contarían como no encontradas. */
    private suspend fun recover(detail: String? = null, work: suspend () -> BackupSummary) {
        _step.value = FirstRunStep.Working
        try {
            // Termina aunque se cierre la pantalla; si se cierra la app entera, la marca hace que se vuelva a ofrecer.
            withContext(NonCancellable) {
                folder.restoring = true
                scanner.scan()
                _result.value = RestoreResult.Done(work())
                decided()
            }
            next()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            problems.record(ErrorCode.DATA_RESTORE, e, detail)
            _result.value = RestoreResult.Failed
            _step.value = FirstRunStep.Offer(folder.libraryLost())
        }
    }
}

/** Abre en Descargas/Surco, donde "Guardar respaldo" deja el archivo. */
private class OpenBackupFile : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, BACKUP_FOLDER_HINT.toUri())
}

private const val BACKUP_FOLDER_HINT = "content://com.android.externalstorage.documents/document/primary%3ADownload%2FSurco"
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
                is RestoreResult.Done -> resources.backupImportedText(shown.summary)
            },
        )
        viewModel.onResultShown()
    }
    val pickFile = rememberLauncherForActivityResult(OpenBackupFile()) { uri -> viewModel.onFilePicked(uri?.toString()) }
    when (val current = step) {
        FirstRunStep.Hidden, FirstRunStep.Working -> Unit

        FirstRunStep.AskFiles -> FilesAccessDialog(viewModel::onFilesAnswered)

        is FirstRunStep.OfferSaved -> SavedDataDialog(current, onUse = viewModel::useSaved, onFresh = viewModel::startFresh)

        FirstRunStep.AskAccess -> {
            val ask = rememberPhoneAccessRequest(viewModel::onAccessAnswered)
            LaunchedEffect(Unit) { ask() }
        }

        is FirstRunStep.Offer -> SonoraDialog(
            onDismissRequest = viewModel::skipRestore,
            title = { Text(stringResource(if (current.lost) R.string.lost_library_title else R.string.restore_offer_title)) },
            text = { Text(stringResource(if (current.lost) R.string.lost_library_no_copy else R.string.restore_offer_message)) },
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

@Composable
private fun FilesAccessDialog(onAnswered: () -> Unit) {
    val ask = rememberFilesAccessRequest(onAnswered)
    SonoraDialog(
        onDismissRequest = onAnswered,
        title = { Text(stringResource(R.string.data_folder_access_title)) },
        text = { Text(stringResource(R.string.data_folder_access_message)) },
        confirmButton = { TextButton(onClick = ask) { Text(stringResource(R.string.data_folder_access_allow)) } },
        dismissButton = { TextButton(onClick = onAnswered) { Text(stringResource(R.string.data_folder_access_skip)) } },
    )
}

/** Tocar fuera no decide nada: hay que elegir una de las dos. */
@Composable
private fun SavedDataDialog(offer: FirstRunStep.OfferSaved, onUse: () -> Unit, onFresh: () -> Unit) {
    val saved = offer.saved
    val date = remember(saved.savedAtMs) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(saved.savedAtMs)) }
    val likes = pluralStringResource(R.plurals.saved_data_likes, saved.likes, saved.likes)
    val lists = pluralStringResource(R.plurals.saved_data_playlists, saved.playlists, saved.playlists)
    SonoraDialog(
        onDismissRequest = {},
        title = { Text(stringResource(if (offer.lost) R.string.lost_library_title else R.string.saved_data_title)) },
        text = {
            Text(stringResource(if (offer.lost) R.string.lost_library_message else R.string.saved_data_message, likes, lists, date))
        },
        confirmButton = {
            TextButton(onClick = onUse) {
                Text(stringResource(if (offer.lost) R.string.lost_library_use else R.string.saved_data_use))
            }
        },
        dismissButton = { TextButton(onClick = onFresh) { Text(stringResource(R.string.saved_data_fresh)) } },
    )
}
