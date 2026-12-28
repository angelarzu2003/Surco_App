package dev.angel.sonora.core.data.video

import dev.angel.sonora.core.database.dao.VideoTopicDao
import dev.angel.sonora.core.database.entity.VideoTopicEntity
import dev.angel.sonora.core.database.entity.VideoTopicVideoEntity
import dev.angel.sonora.core.database.entity.VideoTopicWithVideos
import dev.angel.sonora.core.domain.model.SearchRelevance
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoTopic
import dev.angel.sonora.core.domain.repository.VideoTopics
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Lo buscado y lo abierto en Videos, en la base cifrada del teléfono: nunca sale de ahí ni va en los respaldos. */
@Singleton
class RoomVideoTopics @Inject constructor(private val dao: VideoTopicDao) : VideoTopics {

    override fun observe(): Flow<List<VideoTopic>> = dao.observe().map { rows -> rows.map { it.toDomain() } }

    override suspend fun searched(query: String, results: List<VideoResult>) {
        val label = query.trim().take(MAX_LABEL)
        if (label.isEmpty()) return
        // "Café Tacvba" y "cafe tacvba" son la misma búsqueda.
        save("q:${SearchRelevance.normalize(label).ifBlank { label }}", label, VideoTopic.Kind.SEARCH, results)
    }

    override suspend fun opened(video: VideoResult, related: List<VideoResult>) =
        save("v:${video.id}", video.title, VideoTopic.Kind.OPENED, related)

    override suspend fun renew(topic: VideoTopic, videos: List<VideoResult>) {
        val rows = rows(topic.key, videos)
        if (rows.isNotEmpty()) dao.replaceVideos(topic.key, rows)
    }

    override suspend fun forget(topic: VideoTopic) = dao.delete(topic.key)

    override suspend fun clear(kind: VideoTopic.Kind) = dao.clear(kind.name)

    private suspend fun save(key: String, label: String, kind: VideoTopic.Kind, videos: List<VideoResult>) {
        val rows = rows(key, videos)
        if (rows.isEmpty()) return
        dao.save(VideoTopicEntity(key, label, kind.name, System.currentTimeMillis(), times = 1), rows, TOPICS)
    }

    /** Sin los en vivo: mañana ya no están. */
    private fun rows(key: String, videos: List<VideoResult>) =
        videos.filterNot { it.isLive }.distinctBy { it.id }.take(VIDEOS_PER_TOPIC).mapIndexed { index, video ->
            VideoTopicVideoEntity(
                topicKey = key,
                videoId = video.id,
                position = index,
                title = video.title,
                channel = video.channel,
                durationMs = video.durationMs,
                thumbnailUrl = video.thumbnailUrl,
                views = video.views,
            )
        }

    private fun VideoTopicWithVideos.toDomain() = VideoTopic(
        key = topic.key,
        label = topic.label,
        kind = VideoTopic.Kind.entries.firstOrNull { it.name == topic.kind } ?: VideoTopic.Kind.SEARCH,
        usedAtMs = topic.usedAtMs,
        times = topic.times,
        videos = videos.sortedBy { it.position }
            .map { VideoResult(it.videoId, it.title, it.channel, it.durationMs, it.thumbnailUrl, it.views) },
    )

    private companion object {
        /** De cada clase (búsquedas y videos abiertos). */
        const val TOPICS = 30
        const val VIDEOS_PER_TOPIC = 40
        const val MAX_LABEL = 80
    }
}
