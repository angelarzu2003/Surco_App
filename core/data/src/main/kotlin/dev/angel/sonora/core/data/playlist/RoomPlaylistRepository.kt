package dev.angel.sonora.core.data.playlist

import androidx.room.withTransaction
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.data.library.shortName
import dev.angel.sonora.core.data.mapper.toDomain
import dev.angel.sonora.core.database.SonoraDatabase
import dev.angel.sonora.core.database.dao.PlaylistDao
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.database.entity.PlaylistArtwork
import dev.angel.sonora.core.database.entity.PlaylistEntity
import dev.angel.sonora.core.database.entity.PlaylistRemovedEntity
import dev.angel.sonora.core.database.entity.PlaylistTrackEntity
import dev.angel.sonora.core.domain.model.AddToPlaylistResult
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistEntry
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.PlaylistSnapshot
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.ordering.FractionalPosition
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class RoomPlaylistRepository @Inject constructor(
    private val db: SonoraDatabase,
    private val playlistDao: PlaylistDao,
    private val trackDao: TrackDao,
    @IoDispatcher private val io: CoroutineDispatcher,
) : PlaylistRepository {

    private fun now() = System.currentTimeMillis()

    override fun observePlaylists(): Flow<List<Playlist>> =
        combine(playlistDao.observePlaylists(), playlistDao.observeArtwork()) { playlists, artwork ->
            val byPlaylist = artwork.groupPreview()
            playlists.map { it.toDomain(byPlaylist[it.playlist.id].orEmpty()) }
        }

    override fun observePlaylist(id: PlaylistId): Flow<Playlist?> =
        combine(playlistDao.observePlaylist(id.value), playlistDao.observeArtwork()) { playlist, artwork ->
            playlist?.toDomain(artwork.groupPreview()[id.value].orEmpty())
        }

    override fun observeEntries(id: PlaylistId): Flow<List<PlaylistEntry>> =
        playlistDao.observeEntries(id.value).map { rows -> rows.map { it.toDomain() } }

    override suspend fun getEntries(id: PlaylistId): List<PlaylistEntry> = withContext(io) {
        playlistDao.getEntries(id.value).map { it.toDomain() }
    }

    override suspend fun create(name: String, description: String): PlaylistId = withContext(io) {
        val now = now()
        val id = playlistDao.insertPlaylist(
            PlaylistEntity(
                name = name.trim().shortName(),
                description = description.trim().shortName(MAX_DESCRIPTION),
                coverUri = null,
                createdAt = now,
                updatedAt = now,
            ),
        )
        PlaylistId(id)
    }

    override suspend fun setSource(id: PlaylistId, sourceUrl: String?) = withContext(io) {
        playlistDao.updateSource(id.value, sourceUrl)
    }

    override suspend fun update(id: PlaylistId, name: String, description: String) = withContext(io) {
        playlistDao.updatePlaylist(id.value, name.trim().shortName(), description.trim().shortName(MAX_DESCRIPTION), now())
    }

    override suspend fun setCover(id: PlaylistId, coverUri: String?) = withContext(io) {
        playlistDao.updateCover(id.value, coverUri, now())
    }

    override suspend fun delete(id: PlaylistId): PlaylistSnapshot? = withContext(io) {
        db.withTransaction {
            val entity = playlistDao.getPlaylist(id.value) ?: return@withTransaction null
            val entries = playlistDao.getEntries(id.value).map { it.toDomain() }
            val removed = playlistDao.removedUris(id.value).toSet()
            playlistDao.deletePlaylist(id.value)
            val playlist = Playlist(
                id = id,
                name = entity.name,
                description = entity.description,
                coverUri = entity.coverUri,
                trackCount = entries.size,
                createdAtMs = entity.createdAt,
                updatedAtMs = entity.updatedAt,
                previewArtwork = emptyList(),
                // Sin el enlace, "Deshacer" devolvía la lista pero dejaba de actualizarse sola.
                sourceUrl = entity.sourceUrl,
            )
            PlaylistSnapshot(playlist, entries, removed)
        }
    }

    override suspend fun restore(snapshot: PlaylistSnapshot) = withContext(io) {
        db.withTransaction {
            val p = snapshot.playlist
            playlistDao.restorePlaylist(
                PlaylistEntity(p.id.value, p.name, p.description, p.coverUri, p.createdAtMs, p.updatedAtMs, p.sourceUrl),
            )
            playlistDao.insertRemoved(snapshot.removed.map { PlaylistRemovedEntity(p.id.value, it) })
            // Si alguna canción desapareció del teléfono mientras tanto, se omite.
            val stillThere = snapshot.entries.map { it.track.id.value }.distinct()
                .chunked(SQL_CHUNK)
                .flatMap { trackDao.getTracks(it) }
                .mapTo(HashSet()) { it.track.id }
            val now = now()
            playlistDao.insertEntries(
                snapshot.entries
                    .filter { it.track.id.value in stillThere }
                    .map { PlaylistTrackEntity(it.entryId, p.id.value, it.track.id.value, it.position, now) },
            )
        }
    }

    override suspend fun addTracks(id: PlaylistId, trackIds: List<TrackId>, allowDuplicates: Boolean): AddToPlaylistResult =
        withContext(io) {
            db.withTransaction {
                val ids = trackIds.map { it.value }
                if (!allowDuplicates) {
                    val duplicates = ids.distinct().chunked(SQL_CHUNK)
                        .flatMap { playlistDao.existingTrackIds(id.value, it) }
                    if (duplicates.isNotEmpty()) {
                        return@withTransaction AddToPlaylistResult.Duplicates(duplicates.mapTo(HashSet()) { TrackId(it) })
                    }
                }
                val now = now()
                var last = playlistDao.maxPosition(id.value)
                val entries = ids.map { trackId ->
                    val position = FractionalPosition.append(last)
                    last = position
                    PlaylistTrackEntity(playlistId = id.value, trackId = trackId, position = position, addedAt = now)
                }
                playlistDao.insertEntries(entries)
                ids.distinct().chunked(SQL_CHUNK).forEach { playlistDao.forgetRemoved(id.value, it) }
                playlistDao.touch(id.value, now)
                AddToPlaylistResult.Added(entries.size)
            }
        }

    override suspend fun moveEntry(id: PlaylistId, entryId: Long, toIndex: Int) = withContext(io) {
        db.withTransaction {
            val ordered = playlistDao.positions(id.value)
            val from = ordered.indexOfFirst { it.entryId == entryId }
            if (from < 0) return@withTransaction
            val to = toIndex.coerceIn(ordered.indices)

            var newPosition = FractionalPosition.forMove(ordered.map { it.position }, from, to)
            if (newPosition == null) {
                // Las posiciones se juntaron demasiado tras muchos movimientos: se renumera una vez.
                val fresh = FractionalPosition.evenlySpaced(ordered.size)
                ordered.forEachIndexed { i, entry -> playlistDao.updatePosition(entry.entryId, fresh[i]) }
                newPosition = FractionalPosition.forMove(fresh, from, to) ?: return@withTransaction
            }
            playlistDao.updatePosition(entryId, newPosition)
            playlistDao.touch(id.value, now())
        }
    }

    override suspend fun removeEntry(id: PlaylistId, entryId: Long): PlaylistEntry? = withContext(io) {
        db.withTransaction {
            val entity = playlistDao.getEntry(entryId) ?: return@withTransaction null
            val track = trackDao.getTracks(listOf(entity.trackId)).firstOrNull()
            playlistDao.deleteEntry(entryId)
            // Solo importa en las que se ponen al día solas desde su enlace.
            val linked = playlistDao.getPlaylist(id.value)?.sourceUrl != null
            if (linked && track != null) playlistDao.insertRemoved(listOf(PlaylistRemovedEntity(id.value, track.track.uri)))
            playlistDao.touch(id.value, now())
            track?.let { PlaylistEntry(entity.entryId, entity.position, it.toDomain()) }
        }
    }

    override suspend fun restoreEntry(id: PlaylistId, entry: PlaylistEntry) = withContext(io) {
        playlistDao.insertEntries(
            listOf(PlaylistTrackEntity(entry.entryId, id.value, entry.track.id.value, entry.position, now())),
        )
        playlistDao.forgetRemoved(id.value, listOf(entry.track.id.value))
        playlistDao.touch(id.value, now())
    }

    override suspend fun removedSongs(id: PlaylistId): Set<String> = withContext(io) { playlistDao.removedUris(id.value).toSet() }

    override suspend fun rememberRemoved(id: PlaylistId, uris: Set<String>) = withContext(io) {
        playlistDao.insertRemoved(uris.map { PlaylistRemovedEntity(id.value, it) })
    }

    private fun List<PlaylistArtwork>.groupPreview(): Map<Long, List<String>> =
        groupBy({ it.playlistId }, { it.artworkUri }).mapValues { it.value.take(PREVIEW_ARTWORK_COUNT) }

    private companion object {
        const val SQL_CHUNK = 500
        const val PREVIEW_ARTWORK_COUNT = 4
        const val MAX_DESCRIPTION = 5_000
    }
}
