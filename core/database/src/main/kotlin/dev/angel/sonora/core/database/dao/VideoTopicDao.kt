package dev.angel.sonora.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import dev.angel.sonora.core.database.entity.VideoTopicEntity
import dev.angel.sonora.core.database.entity.VideoTopicVideoEntity
import dev.angel.sonora.core.database.entity.VideoTopicWithVideos
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoTopicDao {
    @Transaction
    @Query("SELECT * FROM video_topics ORDER BY usedAtMs DESC")
    fun observe(): Flow<List<VideoTopicWithVideos>>

    @Query("SELECT times FROM video_topics WHERE topicKey = :key")
    suspend fun times(key: String): Int?

    @Upsert
    suspend fun upsert(topic: VideoTopicEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(videos: List<VideoTopicVideoEntity>)

    @Query("DELETE FROM video_topic_videos WHERE topicKey = :key")
    suspend fun deleteVideos(key: String)

    @Query("DELETE FROM video_topics WHERE topicKey = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM video_topics WHERE kind = :kind")
    suspend fun clear(kind: String)

    /** Quedan los [keep] más recientes de cada clase. */
    @Query(
        """
        DELETE FROM video_topics WHERE kind = :kind AND topicKey NOT IN
            (SELECT topicKey FROM video_topics WHERE kind = :kind ORDER BY usedAtMs DESC LIMIT :keep)
        """,
    )
    suspend fun trim(kind: String, keep: Int)

    /** Cambia los videos de un tema que sigue ahí. */
    @Transaction
    suspend fun replaceVideos(key: String, videos: List<VideoTopicVideoEntity>) {
        if (times(key) == null) return
        deleteVideos(key)
        insert(videos)
    }

    /** El tema con los videos de ahora; los que traía de antes se cambian. */
    @Transaction
    suspend fun save(topic: VideoTopicEntity, videos: List<VideoTopicVideoEntity>, keep: Int) {
        upsert(topic.copy(times = (times(topic.key) ?: 0) + 1))
        deleteVideos(topic.key)
        insert(videos)
        trim(topic.kind, keep)
    }
}
