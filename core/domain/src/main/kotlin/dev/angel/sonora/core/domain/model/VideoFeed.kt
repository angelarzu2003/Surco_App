package dev.angel.sonora.core.domain.model

import kotlin.math.ln
import kotlin.math.pow

/** Un tema del que recomendar: algo que se buscó o un video que se abrió, con los videos que YouTube mandó entonces. */
data class VideoTopic(
    val key: String,
    /** Lo que se escribió o el título del video. */
    val label: String,
    val kind: Kind,
    val usedAtMs: Long,
    /** Cuántas veces se buscó (o se abrió). */
    val times: Int = 1,
    val videos: List<VideoResult> = emptyList(),
) {
    enum class Kind { SEARCH, OPENED }
}

/** Un video recomendado y por qué sale. */
data class VideoPick(val video: VideoResult, val because: VideoTopic)

/**
 * "Para ti" en la pestaña Videos. Los temas recientes y los que más se repiten van primero, y se toma un video de cada
 * uno por vuelta: así no salen veinte seguidos de lo último que se buscó.
 */
object VideoFeed {
    private const val DAY_MS = 86_400_000.0

    /** A la semana un tema pesa la mitad. */
    private const val HALF_LIFE_DAYS = 7.0
    private const val MAX_PICKS = 60

    /** Cuántos videos se corre cada tema al pedir otros (deslizar hacia abajo). */
    private const val STEP = 3

    /**
     * [seen]: los que ya se vieron, que no se repiten aquí. [turn] cambia cada vez que se piden otros: cada tema empieza más
     * adelante en su lista.
     */
    fun mix(topics: List<VideoTopic>, seen: Set<String>, nowMs: Long, turn: Int = 0): List<VideoPick> {
        val queues = topics
            .sortedByDescending { weight(it, nowMs) }
            .map { topic -> topic to ArrayDeque(topic.videos.filterNot { it.id in seen || it.isLive }.rotated(turn * STEP)) }
        val taken = HashSet<String>()
        val picks = ArrayList<VideoPick>()
        while (picks.size < MAX_PICKS && queues.any { it.second.isNotEmpty() }) {
            for ((topic, videos) in queues) {
                val lastChannel = picks.lastOrNull()?.video?.channel
                while (videos.isNotEmpty() && videos.first().id in taken) videos.removeFirst()
                // Dos seguidos del mismo canal no, si el tema tiene de otro.
                val index = videos.indexOfFirst { it.id !in taken && it.channel != lastChannel }.coerceAtLeast(0)
                val next = videos.getOrNull(index) ?: continue
                videos.removeAt(index)
                taken += next.id
                picks += VideoPick(next, topic)
            }
        }
        return picks.take(MAX_PICKS)
    }

    private fun weight(topic: VideoTopic, nowMs: Long): Double {
        val days = (nowMs - topic.usedAtMs).coerceAtLeast(0) / DAY_MS
        return 0.5.pow(days / HALF_LIFE_DAYS) * (1 + ln(topic.times.coerceAtLeast(1).toDouble()))
    }

    private fun <T> List<T>.rotated(by: Int): List<T> = if (isEmpty()) this else (by % size).let { drop(it) + take(it) }
}
