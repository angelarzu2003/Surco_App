package dev.angel.sonora.core.data.online

import androidx.room.withTransaction
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.data.library.shortName
import dev.angel.sonora.core.data.mapper.toDomain
import dev.angel.sonora.core.database.SonoraDatabase
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class RoomRemoteTrackRepository @Inject constructor(
    private val db: SonoraDatabase,
    private val trackDao: TrackDao,
    @IoDispatcher private val io: CoroutineDispatcher,
) : RemoteTrackRepository {

    override suspend fun upsert(tracks: List<RemoteTrack>): List<Track> = withContext(io) {
        if (tracks.isEmpty()) return@withContext emptyList()
        val ids = db.withTransaction {
            tracks.groupBy { it.source }.flatMap { (source, group) -> saveGroup(source, group) }.toMap()
        }
        val byId = trackDao.getTracks(ids.values.distinct()).associateBy { it.track.id }
        tracks.mapNotNull { remote -> ids[remote.key]?.let(byId::get)?.toDomain() }
    }

    /** Las que ya estaban se dejan igual (conservan fecha y datos); solo se insertan las nuevas. */
    private suspend fun saveGroup(source: TrackSource, group: List<RemoteTrack>): List<Pair<String, Long>> {
        val sourceIds = group.map { it.sourceId }.distinct()
        val existing = sourceIds.chunked(SQL_CHUNK)
            .flatMap { trackDao.idsForSourceIds(source.key, it) }
            .associate { it.sourceId to it.id }
        val now = System.currentTimeMillis() / MS_PER_SECOND
        val fresh = group.filter { it.sourceId !in existing }.distinctBy { it.sourceId }.map { it.toEntity(now) }
        fresh.chunked(SQL_CHUNK).forEach { trackDao.upsert(it) }
        val inserted = if (fresh.isEmpty()) {
            emptyMap()
        } else {
            fresh.map { it.sourceId }.chunked(SQL_CHUNK)
                .flatMap { trackDao.idsForSourceIds(source.key, it) }
                .associate { it.sourceId to it.id }
        }
        val all = existing + inserted
        return group.mapNotNull { remote -> all[remote.sourceId]?.let { remote.key to it } }
    }

    override suspend fun get(source: TrackSource, sourceId: String): Track? = withContext(io) {
        trackDao.getBySource(source.key, sourceId)?.toDomain()
    }

    override suspend fun setMissingArtwork(id: TrackId, url: String) = withContext(io) {
        trackDao.setMissingArtwork(id.value, url)
    }

    override suspend fun pruneOrphans(epochSec: Long, keep: Set<Long>): Int = withContext(io) {
        trackDao.deleteOrphanRemote(epochSec, keep.toList())
    }

    private companion object {
        const val SQL_CHUNK = 500
        const val MS_PER_SECOND = 1000L
    }
}

private val RemoteTrack.key: String get() = "${source.key}:$sourceId"

private fun RemoteTrack.toEntity(nowEpochSec: Long) = TrackEntity(
    source = source.key,
    sourceId = sourceId,
    uri = uri,
    title = title.shortName(),
    artist = artist.shortName(),
    album = album.shortName(),
    albumId = null,
    durationMs = durationMs,
    trackNumber = null,
    year = null,
    genre = genre?.shortName(),
    folder = null,
    mimeType = null,
    bitrateKbps = null,
    sampleRateHz = null,
    bitDepth = null,
    sizeBytes = null,
    artworkUri = artworkUrl,
    dateAdded = nowEpochSec,
)
