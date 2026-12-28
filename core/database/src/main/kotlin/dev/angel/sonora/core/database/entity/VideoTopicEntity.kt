package dev.angel.sonora.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/** Algo que se buscó en Videos o un video que se abrió: de ahí salen las recomendaciones. */
@Entity(tableName = "video_topics", indices = [Index("usedAtMs")])
data class VideoTopicEntity(
    /** "q:guitarra fácil" o "v:dQw4w9WgXcQ". */
    @PrimaryKey @ColumnInfo(name = "topicKey") val key: String,
    val label: String,
    /** SEARCH u OPENED. */
    val kind: String,
    val usedAtMs: Long,
    val times: Int,
)

/** Los videos que YouTube mandó con ese tema, en su orden. */
@Entity(
    tableName = "video_topic_videos",
    primaryKeys = ["topicKey", "videoId"],
    foreignKeys = [
        ForeignKey(
            entity = VideoTopicEntity::class,
            parentColumns = ["topicKey"],
            childColumns = ["topicKey"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class VideoTopicVideoEntity(
    val topicKey: String,
    val videoId: String,
    val position: Int,
    val title: String,
    val channel: String,
    val durationMs: Long,
    val thumbnailUrl: String?,
    val views: Long?,
)

data class VideoTopicWithVideos(
    @Embedded val topic: VideoTopicEntity,
    @Relation(parentColumn = "topicKey", entityColumn = "topicKey") val videos: List<VideoTopicVideoEntity>,
)
