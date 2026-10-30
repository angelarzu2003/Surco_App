package dev.angel.sonora.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import dev.angel.sonora.core.database.entity.VideoHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoHistoryDao {
    @Query("SELECT * FROM video_history ORDER BY watchedAtMs DESC LIMIT :limit")
    fun observe(limit: Int): Flow<List<VideoHistoryEntity>>

    @Query("SELECT * FROM video_history WHERE videoId = :id")
    suspend fun get(id: String): VideoHistoryEntity?

    @Upsert
    suspend fun upsert(entry: VideoHistoryEntity)

    @Query("DELETE FROM video_history WHERE videoId = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM video_history")
    suspend fun clear()

    /** Se guardan los [keep] más recientes; el historial no crece para siempre. */
    @Query("DELETE FROM video_history WHERE videoId NOT IN (SELECT videoId FROM video_history ORDER BY watchedAtMs DESC LIMIT :keep)")
    suspend fun trim(keep: Int)
}
