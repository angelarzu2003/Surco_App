package dev.angel.sonora.core.data.video

import dev.angel.sonora.core.database.dao.VideoHistoryDao
import dev.angel.sonora.core.database.entity.VideoHistoryEntity
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.WatchedVideo
import dev.angel.sonora.core.domain.repository.VideoHistory
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Historial de videos en Room. Al guardar casi al final se anota 0 (visto completo): la próxima vez empieza desde el
 * principio. Los primeros segundos tampoco cuentan como "seguir viendo".
 */
@Singleton
class RoomVideoHistory @Inject constructor(private val dao: VideoHistoryDao) : VideoHistory {

    override fun observe(): Flow<List<WatchedVideo>> = dao.observe(SHOWN).map { rows -> rows.map { it.toDomain() } }

    override suspend fun position(id: String): Long? = dao.get(id)?.positionMs?.takeIf { it >= MIN_RESUME_MS }

    override suspend fun save(video: VideoResult, positionMs: Long) {
        val finished = video.durationMs > 0 && positionMs >= video.durationMs - END_MARGIN_MS
        dao.upsert(
            VideoHistoryEntity(
                videoId = video.id,
                title = video.title,
                channel = video.channel,
                durationMs = video.durationMs,
                thumbnailUrl = video.thumbnailUrl,
                positionMs = if (finished) 0 else positionMs.coerceAtLeast(0),
                watchedAtMs = System.currentTimeMillis(),
            ),
        )
        dao.trim(KEEP)
    }

    override suspend fun remove(id: String) = dao.delete(id)

    override suspend fun clear() = dao.clear()

    private fun VideoHistoryEntity.toDomain() = WatchedVideo(
        video = VideoResult(videoId, title, channel, durationMs, thumbnailUrl),
        positionMs = positionMs,
        watchedAtMs = watchedAtMs,
    )

    private companion object {
        const val SHOWN = 100
        const val KEEP = 500
        const val MIN_RESUME_MS = 5_000L
        const val END_MARGIN_MS = 15_000L
    }
}
