package dev.angel.sonora.feature.playlists

import android.content.res.Resources
import android.net.Uri
import dev.angel.sonora.core.domain.model.PlaylistFormat
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.Messenger
import dev.angel.sonora.feature.playlists.R as PlaylistsR
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Lo del menú de una lista que tarda o puede fallar: lo hace en [scope] y avisa cómo quedó. */
internal class PlaylistWork(
    private val viewModel: PlaylistDetailViewModel,
    private val messenger: Messenger,
    private val resources: Resources,
    private val scope: CoroutineScope,
) {
    fun delete(onDeleted: () -> Unit) = launch {
        val snapshot = viewModel.delete() ?: return@launch
        messenger.show(
            resources.getString(PlaylistsR.string.playlist_deleted).format(snapshot.playlist.name),
            resources.getString(PlaylistsR.string.action_undo),
            viewModel.undoDelete(snapshot),
        )
        onDeleted()
    }

    fun refresh() = launch {
        val message = when (val added = viewModel.refreshFromLink()) {
            null -> resources.getString(R.string.link_import_unreadable)
            0 -> resources.getString(PlaylistsR.string.playlist_up_to_date)
            else -> resources.getQuantityString(PlaylistsR.plurals.playlist_refreshed, added, added)
        }
        messenger.show(message)
    }

    fun removeDuplicates() = launch {
        val removed = viewModel.removeDuplicates()
        val message = if (removed == 0) {
            resources.getString(PlaylistsR.string.playlist_no_duplicates)
        } else {
            resources.getQuantityString(PlaylistsR.plurals.playlist_duplicates_removed, removed, removed)
        }
        messenger.show(message)
    }

    /** [uri] null: se cerró el selector sin elegir. */
    fun changeCover(uri: Uri?) {
        if (uri == null) return
        launch {
            if (!viewModel.changeCover(uri.toString())) messenger.show(resources.getString(PlaylistsR.string.playlist_cover_failed))
        }
    }

    fun export(format: PlaylistFormat, uri: Uri?) {
        if (uri == null) return
        launch {
            val count = viewModel.export(format, uri.toString())
            val message = if (count == null) {
                resources.getString(PlaylistsR.string.playlist_export_failed)
            } else {
                resources.getQuantityString(PlaylistsR.plurals.playlist_exported, count, count)
            }
            messenger.show(message)
        }
    }

    private fun launch(block: suspend CoroutineScope.() -> Unit) {
        scope.launch(block = block)
    }
}
