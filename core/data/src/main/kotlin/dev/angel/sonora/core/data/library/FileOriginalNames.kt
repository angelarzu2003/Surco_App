package dev.angel.sonora.core.data.library

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.OriginalNames
import dev.angel.sonora.core.domain.repository.RenamedTrack
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** El nombre que trae un archivo. */
data class FileName(val title: String, val artist: String, val album: String)

/** Lee el nombre del archivo como lo haría un escaneo; null si ya no existe o no hay acceso. */
fun interface FileNameReader {
    fun read(uri: String): FileName?
}

/** [OriginalNames] con la tabla de lo que Surco corrige de cada archivo y una lectura nueva del archivo. */
class FileOriginalNames @Inject constructor(
    private val trackDao: TrackDao,
    private val library: LibraryRepository,
    private val files: FileNameReader,
    @IoDispatcher private val io: CoroutineDispatcher,
) : OriginalNames {

    override suspend fun renamed(): List<RenamedTrack> = withContext(io) {
        val changed = trackDao.artworkOverrides().filter { it.title != null }.mapTo(HashSet()) { it.sourceId }
        library.observeTracks(TrackFilter.All).first()
            .filter { !it.isRemote && FolderLibraryReader.sourceIdOf(it.uri) in changed }
            .mapNotNull(::original)
    }

    private fun original(track: Track): RenamedTrack? {
        val name = files.read(track.uri)?.takeIf { it.title.isNotBlank() } ?: return null
        val same = name.title == track.title.trim() && name.artist == track.artist
        return if (same) null else RenamedTrack(track, name.title, name.artist, name.album)
    }
}

/** Igual que el escaneo: MediaStore para la música del teléfono y las etiquetas para las carpetas elegidas. */
class AndroidFileNameReader @Inject constructor(@ApplicationContext private val context: Context, private val tags: AudioTagReader) :
    FileNameReader {

    override fun read(uri: String): FileName? = try {
        val parsed = uri.toUri()
        when {
            parsed.authority == MediaStore.AUTHORITY -> fromMediaStore(parsed)
            parsed.scheme == ContentResolver.SCHEME_CONTENT -> fromDocument(parsed)
            else -> null
        }
    } catch (_: SecurityException) {
        // Sin permiso para ese archivo: no se sabe su nombre y se queda como está.
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun fromMediaStore(uri: Uri): FileName? = context.contentResolver.query(uri, MEDIA_COLUMNS, null, null, null)?.use { row ->
        fun text(column: Int) = row.getString(column)?.takeIf { it != MediaStore.UNKNOWN_STRING }?.trim().orEmpty()
        if (row.moveToFirst()) FileName(row.getString(0).orEmpty().trim(), text(1), text(2)) else null
    }

    private fun fromDocument(uri: Uri): FileName? {
        val name = DocumentsContract.getDocumentId(uri).substringAfterLast('/').substringAfterLast(':')
        val read = tags.read(AudioDocument(uri.toString(), name, null, 0, 0, null))
        // Sin duración no se pudo leer: usar el nombre del archivo borraría las etiquetas que sí tiene.
        if (read.durationMs == 0L) return null
        val (nameArtist, nameTitle) = FolderLibraryReader.namesFromFile(name)
        return FileName(
            title = read.title?.trim().orEmpty().ifEmpty { nameTitle },
            artist = read.artist?.trim().orEmpty().ifEmpty { nameArtist },
            album = read.album?.trim().orEmpty(),
        )
    }

    private companion object {
        val MEDIA_COLUMNS = arrayOf(MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM)
    }
}
