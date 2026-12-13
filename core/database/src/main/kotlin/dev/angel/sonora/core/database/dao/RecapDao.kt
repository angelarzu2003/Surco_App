package dev.angel.sonora.core.database.dao

import androidx.room.Dao
import androidx.room.Query

/** Consultas del resumen mensual y anual sobre `play_events`. */
@Dao
interface RecapDao {
    @Query(
        """
        SELECT e.trackId, e.startedAt, e.listenedMs, e.fraction, e.origin, t.artist, t.genre, t.durationMs, f.bpm
        FROM play_events e
        JOIN tracks t ON t.id = e.trackId
        LEFT JOIN track_features f ON f.trackId = e.trackId
        WHERE e.startedAt >= :fromMs AND e.startedAt < :toMs
        """,
    )
    suspend fun events(fromMs: Long, toMs: Long): List<RecapEventRow>

    /** Canciones cuya primera escucha de todo el historial cae en el periodo (los descubrimientos). */
    @Query(
        """
        SELECT trackId, MIN(startedAt) AS at FROM play_events GROUP BY trackId
        HAVING MIN(startedAt) >= :fromMs AND MIN(startedAt) < :toMs
        """,
    )
    suspend fun firstPlaysBetween(fromMs: Long, toMs: Long): List<TrackTime>

    /** Horas (desde 1970) con alguna escucha: alcanza para saber qué meses tienen resumen en cualquier zona horaria. */
    @Query("SELECT DISTINCT startedAt / 3600000 FROM play_events")
    suspend fun playedHours(): List<Long>
}

data class RecapEventRow(
    val trackId: Long,
    val startedAt: Long,
    val listenedMs: Long,
    val fraction: Float,
    val origin: String,
    val artist: String,
    val genre: String?,
    val durationMs: Long,
    val bpm: Float?,
)
