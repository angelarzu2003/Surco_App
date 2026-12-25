package dev.angel.sonora.core.data.playlist

import android.content.Context
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.model.PlaylistFiles
import dev.angel.sonora.core.domain.model.PlaylistFormat
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.PlaylistTransfer
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Exporta listas por el selector de archivos del sistema (Storage Access Framework): la app solo toca el archivo que
 * elegiste, sin permiso de almacenamiento.
 */
class ContentPlaylistTransfer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playlists: PlaylistRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) : PlaylistTransfer {

    override suspend fun export(id: PlaylistId, format: PlaylistFormat, destination: String): Int = withContext(io) {
        val playlist = playlists.observePlaylist(id).first() ?: throw IOException("La lista ya no existe")
        val tracks = playlists.getEntries(id).map { it.track }
        val text = PlaylistFiles.export(playlist.name, tracks, format)
        val output = context.contentResolver.openOutputStream(destination.toUri(), "wt") ?: throw IOException("No se pudo escribir")
        output.bufferedWriter().use { it.write(text) }
        tracks.size
    }
}
