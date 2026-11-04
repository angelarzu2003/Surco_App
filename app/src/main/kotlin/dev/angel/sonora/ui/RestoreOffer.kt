package dev.angel.sonora.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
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
import dev.angel.sonora.core.domain.repository.SavedUserData
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.folders.rememberFilesAccessRequest
import dev.angel.sonora.core.ui.folders.rememberPhoneAccessRequest
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** En qué va la primera vez: la carpeta Sonora, el acceso a la música, recuperar datos y dónde van las descargas. */
sealed interface FirstRunStep {
    data object Hidden : FirstRunStep

    /** Explicar y pedir "Acceso a todos los archivos" para la carpeta Sonora (ADR 0029). */
    data object AskFiles : FirstRunStep

    /** Pedir el permiso de Android para ver la música de todas las carpetas. */
    data object AskAccess : FirstRunStep

    /** "Usar datos de usuario guardados": la carpeta Sonora tiene datos de una instalación anterior. */
    data class OfferSaved(val saved: SavedUserData) : FirstRunStep

    data object Offer : FirstRunStep

    /** ¿Las canciones descargadas van a Sonora/Descargas? */
    data object AskDownloads : FirstRunStep

    /** Permiso de notificaciones (Android 13+): los controles de la música al salir de la app. */
    data object AskNotifications : FirstRunStep

    /** El respaldo trae canciones del teléfono y sin acceso no se pueden enlazar. */
    data class NeedsAccess(val source: String, val phoneSongs: Int) : FirstRunStep

    data object Working : FirstRunStep
}

sealed interface RestoreResult {
    data class Done(val summary: BackupSummary) : RestoreResult

    data object Failed : RestoreResult
}

/**
 * Al entrar por primera vez, cada cosa una sola vez y en este orden: acceso a la carpeta Sonora, acceso a la música,
 * recuperar datos si la app está vacía y dónde guardar las descargas. Con datos en la carpeta Sonora se ofrecen esos;
 * si no, el respaldo manual (se abre el selector en la carpeta donde se guardó). Quien ya tiene datos no ve la oferta.
 */
@HiltViewModel
class FirstRunViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val scanner: LibraryScanner,
    private val backup: LibraryBackup,
    private val folder: UserDataFolder,
) : ViewModel() {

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
            !current.restoreOffered -> restoreStep() ?: return next()
            folder.hasAccess && current.downloadsInSonoraFolder == null -> FirstRunStep.AskDownloads
            !current.notificationsAsked -> FirstRunStep.AskNotifications
            else -> FirstRunStep.Hidden
        }
    }

    /** null si no hay nada que ofrecer (la app ya tiene datos). */
    private suspend fun restoreStep(): FirstRunStep? {
        val hasData =
            library.observeTracks(TrackFilter.Liked).first().isNotEmpty() || playlists.observePlaylists().first().isNotEmpty()
        if (hasData) {
            decided()
            return null
        }
        return folder.saved()?.let { FirstRunStep.OfferSaved(it) } ?: FirstRunStep.Offer
    }

    /** Ya se decidió qué pasa con los datos: desde aquí la carpeta Sonora guarda los de esta instalación. */
    private suspend fun decided() {
        settings.setRestoreOffered()
        try {
            folder.save()
        } catch (
            // Sin espacio o sin permiso al final: el guardado automático lo intenta en el próximo cambio.
            @Suppress("SwallowedException") e: IOException,
        ) {
            return
        }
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

    /** "Usar datos existentes": la música se lee antes para enlazar las canciones del teléfono. */
    fun useSaved() {
        _step.value = FirstRunStep.Working
        viewModelScope.launch {
            try {
                scanner.scan()
                _result.value = RestoreResult.Done(folder.restore())
                decided()
                next()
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

    /** "No, iniciar desde 0": lo guardado se aparta (no se borra) y la carpeta empieza con esta instalación. */
    fun startFresh() {
        _step.value = FirstRunStep.Hidden
        viewModelScope.launch {
            try {
                folder.setAside()
            } catch (
                // Si no se pudo apartar se escribe encima; la copia del día queda en anteriores/.
                @Suppress("SwallowedException") e: IOException,
            ) {
                Unit
            }
            decided()
            next()
        }
    }

    fun onDownloadsAnswered(inSonoraFolder: Boolean) {
        _step.value = FirstRunStep.Hidden
        viewModelScope.launch {
            settings.setDownloadsInSonoraFolder(inSonoraFolder)
            next()
        }
    }

    /** Dijera lo que dijera (o si ya estaba dado): no se vuelve a pedir. */
    fun onNotificationsAnswered() {
        _step.value = FirstRunStep.Hidden
        viewModelScope.launch { settings.setNotificationsAsked() }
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
        viewModelScope.launch {
            decided()
            next()
        }
    }

    fun onResultShown() {
        _result.value = null
    }

    private suspend fun restore(source: String) {
        _step.value = FirstRunStep.Working
        try {
            scanner.scan()
            _result.value = RestoreResult.Done(backup.import(source))
            decided()
            next()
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

        FirstRunStep.AskFiles -> FilesAccessDialog(viewModel::onFilesAnswered)

        is FirstRunStep.OfferSaved -> SavedDataDialog(current.saved, onUse = viewModel::useSaved, onFresh = viewModel::startFresh)

        FirstRunStep.AskDownloads -> DownloadsFolderDialog(viewModel::onDownloadsAnswered)

        FirstRunStep.AskNotifications -> NotificationsRequest(viewModel::onNotificationsAnswered)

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
private fun SavedDataDialog(saved: SavedUserData, onUse: () -> Unit, onFresh: () -> Unit) {
    val date = remember(saved.savedAtMs) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(saved.savedAtMs)) }
    val likes = pluralStringResource(R.plurals.saved_data_likes, saved.likes, saved.likes)
    val lists = pluralStringResource(R.plurals.saved_data_playlists, saved.playlists, saved.playlists)
    SonoraDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.saved_data_title)) },
        text = { Text(stringResource(R.string.saved_data_message, likes, lists, date)) },
        confirmButton = { TextButton(onClick = onUse) { Text(stringResource(R.string.saved_data_use)) } },
        dismissButton = { TextButton(onClick = onFresh) { Text(stringResource(R.string.saved_data_fresh)) } },
    )
}

@Composable
private fun DownloadsFolderDialog(onAnswered: (Boolean) -> Unit) {
    SonoraDialog(
        onDismissRequest = { onAnswered(false) },
        title = { Text(stringResource(R.string.downloads_folder_title)) },
        text = { Text(stringResource(R.string.downloads_folder_message)) },
        confirmButton = { TextButton(onClick = { onAnswered(true) }) { Text(stringResource(R.string.downloads_folder_yes)) } },
        dismissButton = { TextButton(onClick = { onAnswered(false) }) { Text(stringResource(R.string.downloads_folder_no)) } },
    )
}

/**
 * Sin este permiso Android 13+ no muestra las notificaciones de la app. En Android puro los controles de la música
 * salen igual, pero teléfonos como los Vivo los esconden: al salir de la app no había cómo pausar o cambiar de canción.
 */
@Composable
private fun NotificationsRequest(onAnswered: () -> Unit) {
    val context = LocalContext.current
    val answered by rememberUpdatedState(onAnswered)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { answered() }
    LaunchedEffect(Unit) {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (granted) answered() else launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
