package dev.angel.sonora.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import dev.angel.sonora.core.database.entity.DownloadEntity
import dev.angel.sonora.core.database.entity.DownloadWithTrack
import dev.angel.sonora.core.database.entity.LyricsEntity
import dev.angel.sonora.core.database.entity.LyricsOffsetEntity
import dev.angel.sonora.core.database.entity.ProviderEventEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StreamingDao {

    @Transaction
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeDownloads(): Flow<List<DownloadWithTrack>>

    @Transaction
    @Query("SELECT * FROM downloads WHERE trackId = :trackId")
    fun observeDownload(trackId: Long): Flow<DownloadWithTrack?>

    @Transaction
    @Query("SELECT * FROM downloads WHERE trackId = :trackId")
    suspend fun getDownload(trackId: Long): DownloadWithTrack?

    @Upsert
    suspend fun upsertDownload(download: DownloadEntity)

    @Query("UPDATE downloads SET state = 'FAILED', error = :error WHERE trackId = :trackId")
    suspend fun markFailed(trackId: Long, error: String?)

    /** Canciones del teléfono con Me gusta (o No me gusta) o en una lista. */
    @Query(
        """
        SELECT sourceId FROM tracks WHERE source = 'local'
          AND (id IN (SELECT trackId FROM feedback) OR id IN (SELECT trackId FROM playlist_tracks))
        """,
    )
    suspend fun keptLocalIds(): List<String>

    @Query("DELETE FROM downloads WHERE trackId = :trackId")
    suspend fun deleteDownload(trackId: Long)

    @Query("SELECT * FROM lyrics WHERE trackId = :trackId")
    suspend fun getLyrics(trackId: Long): LyricsEntity?

    @Upsert
    suspend fun upsertLyrics(lyrics: LyricsEntity)

    @Query("DELETE FROM lyrics WHERE found = 0")
    suspend fun deleteMissingLyrics()

    @Query("SELECT offsetMs FROM lyrics_offsets WHERE trackId = :trackId")
    fun observeLyricsOffset(trackId: Long): Flow<Long?>

    @Upsert
    suspend fun upsertLyricsOffset(offset: LyricsOffsetEntity)

    @Query("DELETE FROM lyrics_offsets WHERE trackId = :trackId")
    suspend fun deleteLyricsOffset(trackId: Long)

    @Insert
    suspend fun insertEvent(event: ProviderEventEntity)

    @Query("SELECT * FROM provider_events WHERE at >= :since ORDER BY at")
    suspend fun eventsSince(since: Long): List<ProviderEventEntity>

    @Query("SELECT * FROM provider_events WHERE at >= :since ORDER BY at")
    fun observeEventsSince(since: Long): Flow<List<ProviderEventEntity>>

    @Query("DELETE FROM provider_events WHERE at < :before")
    suspend fun deleteEventsBefore(before: Long)
}
