package dev.angel.sonora.ui

import android.content.res.Resources
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.ArtworkLookup
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.Messenger
import dev.angel.sonora.core.ui.actions.rememberSafeScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Los avisos cortos de abajo: uno nuevo quita el anterior. */
private class SnackbarMessenger(private val scope: CoroutineScope, private val host: SnackbarHostState) : Messenger {
    override fun show(message: String, actionLabel: String?, onAction: (suspend () -> Unit)?) {
        scope.launch {
            host.currentSnackbarData?.dismiss()
            // Con botón se queda más tiempo: 4 s no alcanzan para leer y decidir si se deshace.
            val duration = if (actionLabel == null) SnackbarDuration.Short else SnackbarDuration.Long
            val result = host.showSnackbar(message, actionLabel, duration = duration)
            if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }
}

@Composable
internal fun rememberMessenger(host: SnackbarHostState): Messenger {
    val scope = rememberSafeScope()
    return remember(host) { SnackbarMessenger(scope, host) }
}

/** Convierte lo que pasó con una acción ([TrackActionsViewModel.events]) en su aviso, con botón si hay algo que hacer. */
@Composable
internal fun ActionMessages(viewModel: TrackActionsViewModel, messenger: Messenger, onPickArtwork: (Track) -> Unit) {
    val resources = LocalResources.current
    LaunchedEffect(viewModel, resources) {
        viewModel.events.collect { event ->
            val byChoice = event == ActionEvent.Unavailable && viewModel.downloadedOnly.value
            val message = resources.messageFor(event, byChoice)
            // Si no se encontró sola, se ofrece elegirla a mano.
            val notFound = (event as? ActionEvent.Artwork)?.takeIf { it.result == ArtworkLookup.NOT_FOUND }
            when {
                notFound != null ->
                    messenger.show(message, resources.getString(R.string.artwork_picker_action)) { onPickArtwork(notFound.track) }

                byChoice -> messenger.show(message, resources.getString(R.string.downloaded_only_turn_off)) { viewModel.listenOnline() }

                else -> messenger.show(message)
            }
        }
    }
}

/** [byChoice]: no suena en línea por el ajuste "Solo descargadas", no por falta de red. */
@Suppress("CyclomaticComplexMethod") // Un texto por aviso: partirlo no lo aclara.
private fun Resources.messageFor(event: ActionEvent, byChoice: Boolean): String = when (event) {
    ActionEvent.OpenFailed -> getString(R.string.online_open_error)

    ActionEvent.Unavailable -> getString(
        if (byChoice) R.string.downloaded_only_unavailable else R.string.offline_unavailable,
    )

    is ActionEvent.DownloadStarted -> getString(R.string.download_started, event.title)

    ActionEvent.DownloadRemoved -> getString(R.string.download_removed)

    is ActionEvent.FormatKept -> getString(R.string.download_format_kept, event.title)

    is ActionEvent.SongSkipped ->
        getString(if (event.fileMissing) R.string.song_skipped_missing else R.string.song_skipped, event.title)

    is ActionEvent.RadioStarted -> getString(R.string.radio_started, event.title)

    ActionEvent.RadioEmpty -> getString(R.string.radio_empty)

    is ActionEvent.ArtistBlocked -> getString(R.string.artist_blocked, event.artist)

    is ActionEvent.Deleted -> getQuantityString(R.plurals.deleted_from_device, event.count, event.count)

    ActionEvent.MixDownloadPreparing -> getString(R.string.mix_download_preparing)

    is ActionEvent.MixDownloadQueued -> if (event.count == 0) {
        getString(R.string.mix_download_nothing)
    } else {
        getQuantityString(R.plurals.mix_download_queued, event.count, event.count)
    }

    is ActionEvent.Artwork -> when (event.result) {
        ArtworkLookup.FOUND -> getString(R.string.artwork_found, event.track.title)
        ArtworkLookup.NOT_FOUND -> getString(R.string.artwork_not_found, event.track.title)
        ArtworkLookup.OFFLINE -> getString(R.string.settings_find_artwork_offline)
    }
}
