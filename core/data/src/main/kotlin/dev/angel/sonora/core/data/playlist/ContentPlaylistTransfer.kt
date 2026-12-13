package dev.angel.sonora.core.data.playlist

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.model.PlaylistFiles
import dev.angel.sonora.core.domain.model.PlaylistFormat
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.PlaylistImportResult
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.PlaylistTransfer
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Importa y exporta listas por el selector de archivos del sistema (Storage Access Framework): la app solo toca el
 * archivo que elegiste, sin permiso de almacenamiento.
 */
class ContentPlaylistTransfer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playlists: PlaylistRepository,
    private val library: LibraryRepository,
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

    override suspend fun import(source: String, defaultName: String): PlaylistImportResult = withContext(io) {
        val uri = source.toUri()
        val size = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
        // Un archivo de lista pesa unos KB: algo enorme no es una lista (y no se carga entero en memoria).
        if (size != null && size > MAX_FILE_BYTES) throw IOException("Archivo demasiado grande")
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                bytes.write(buffer, 0, read)
                if (bytes.size() > MAX_FILE_BYTES) throw IOException("Archivo demasiado grande")
            }
            bytes.toByteArray().decodeToString()
        } ?: throw IOException("No se pudo leer")
        val parsed = PlaylistFiles.parse(text, displayName(uri))
        val matches = PlaylistFiles.match(parsed.entries, library.observeTracks(TrackFilter.All).first())
        val name = parsed.name?.take(MAX_NAME) ?: defaultName
        val id = playlists.create(name)
        val found = matches.filterNotNull().map { it.id }
        if (found.isNotEmpty()) playlists.addTracks(id, found, allowDuplicates = true)
        PlaylistImportResult(id, name, found.size, parsed.entries.size)
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private companion object {
        const val MAX_FILE_BYTES = 2L * 1024 * 1024
        const val MAX_NAME = 100
        const val BUFFER_BYTES = 8 * 1024
    }
}
