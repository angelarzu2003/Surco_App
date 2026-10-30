package dev.angel.sonora.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Un video visto (función oculta de videos): lo necesario para listarlo y seguir donde se quedó. */
@Entity(tableName = "video_history", indices = [Index("watchedAtMs")])
data class VideoHistoryEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val channel: String,
    val durationMs: Long,
    val thumbnailUrl: String?,
    /** 0 = se terminó (o casi): la próxima vez empieza desde el principio. */
    val positionMs: Long,
    val watchedAtMs: Long,
)
