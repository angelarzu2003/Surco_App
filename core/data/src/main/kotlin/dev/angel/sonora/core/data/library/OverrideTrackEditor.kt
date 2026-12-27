package dev.angel.sonora.core.data.library

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.database.entity.ArtworkOverrideEntity
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.TrackEditor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** [TrackEditor] sobre la tabla de lo que Sonora corrige de cada archivo (la misma de "Buscar carátulas"). */
class OverrideTrackEditor @Inject constructor(private val trackDao: TrackDao, @IoDispatcher private val io: CoroutineDispatcher) :
    TrackEditor {

    override suspend fun rename(track: Track, title: String, artist: String, album: String) = withContext(io) {
        if (track.isRemote) return@withContext
        // En las canciones del teléfono el id de MediaStore es el final del URI.
        val sourceId = track.uri.substringAfterLast('/')
        val newTitle = title.trim().shortName()
        val newArtist = artist.trim().shortName()
        val newAlbum = album.trim().shortName()
        val previous = trackDao.artworkOverride(sourceId)
        // Sin revisión previa la portada no cambia: en la música que da Android, la que diga [PhoneCoverCheck].
        val cover = track.albumId?.takeIf { LocalTrackSync.isMediaStore(track.uri) }?.let(PhoneCover::unchecked) ?: track.artworkUri
        val override = (previous ?: ArtworkOverrideEntity(sourceId, cover, System.currentTimeMillis())).copy(
            title = newTitle,
            artist = newArtist,
            album = newAlbum,
            userEdited = true,
        )
        trackDao.upsertArtworkOverride(override)
        trackDao.renameLocal(sourceId, newTitle, newArtist, newAlbum)
    }
}
