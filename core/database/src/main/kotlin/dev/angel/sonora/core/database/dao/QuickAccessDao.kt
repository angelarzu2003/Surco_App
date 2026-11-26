package dev.angel.sonora.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import dev.angel.sonora.core.database.entity.PlayContextRow
import dev.angel.sonora.core.database.entity.PlaylistTrackRef
import dev.angel.sonora.core.database.entity.QuickAccessPinEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface QuickAccessDao {
    @Query("SELECT * FROM quick_access_pins ORDER BY pinnedAt")
    fun observePins(): Flow<List<QuickAccessPinEntity>>

    @Upsert
    suspend fun pin(pin: QuickAccessPinEntity)

    @Query("DELETE FROM quick_access_pins WHERE `key` = :key")
    suspend fun unpin(key: String)

    @Query(
        """
        SELECT pe.trackId AS trackId, pe.startedAt AS startedAt, t.albumId AS albumId, t.album AS album,
            t.artist AS artist, t.artworkUri AS artworkUri, pe.fraction AS fraction, pe.endReason AS endReason,
            pe.origin AS origin
        FROM play_events pe JOIN tracks t ON t.id = pe.trackId
        WHERE pe.startedAt >= :since ORDER BY pe.startedAt DESC LIMIT :limit
        """,
    )
    suspend fun recentPlays(since: Long, limit: Int): List<PlayContextRow>

    @Query("SELECT playlistId, trackId FROM playlist_tracks")
    suspend fun playlistTracks(): List<PlaylistTrackRef>
}
