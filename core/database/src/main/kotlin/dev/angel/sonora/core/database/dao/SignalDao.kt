package dev.angel.sonora.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import dev.angel.sonora.core.database.TrackQueries
import dev.angel.sonora.core.database.entity.FeedbackEntity
import dev.angel.sonora.core.database.entity.PlayEventEntity
import kotlinx.coroutines.flow.Flow

/** Señales que alimentarán al recomendador: escuchas (implícitas) y "Me gusta" (explícitas). */
@Dao
interface SignalDao {
    @Insert
    suspend fun insertPlayEvent(event: PlayEventEntity)

    /** Para la carpeta de datos (ADR 0029): las escuchas más recientes. */
    @Query("SELECT * FROM play_events ORDER BY startedAt DESC LIMIT :limit")
    suspend fun recentPlayEvents(limit: Int): List<PlayEventEntity>

    /** Cuáles de estas canciones ya sonaron alguna vez ("Música conocida" en la cola). */
    @Query("SELECT DISTINCT trackId FROM play_events WHERE trackId IN (:trackIds)")
    suspend fun playedAmong(trackIds: List<Long>): List<Long>

    @Query("SELECT COUNT(*) FROM play_events")
    suspend fun playEventCount(): Int

    @Insert
    suspend fun insertPlayEvents(events: List<PlayEventEntity>)

    /** Cuándo sonó cada una de estas canciones (para no repetir escuchas al importar el mismo historial otra vez). */
    @Query("SELECT trackId, startedAt FROM play_events WHERE trackId IN (:trackIds)")
    suspend fun playTimes(trackIds: List<Long>): List<PlayTime>

    @Upsert
    suspend fun upsertFeedback(feedback: FeedbackEntity)

    @Upsert
    suspend fun upsertAllFeedback(feedback: List<FeedbackEntity>)

    @Query("DELETE FROM feedback WHERE trackId = :trackId")
    suspend fun deleteFeedback(trackId: Long)

    @Query("SELECT type FROM feedback WHERE trackId = :trackId")
    fun observeFeedback(trackId: Long): Flow<String?>

    /** Ids de "Me gusta" en el orden en que se muestran. */
    @Query("SELECT f.trackId FROM feedback f WHERE f.type = 'LIKE' ORDER BY ${TrackQueries.LIKED_ORDER}")
    suspend fun likedOrder(): List<Long>

    @Query("UPDATE feedback SET position = :position WHERE trackId = :trackId")
    suspend fun setLikedPosition(trackId: Long, position: Double)

    /** Guarda el orden completo de una vez: la lista se actualiza una sola vez, sin parpadear. */
    @Transaction
    suspend fun saveLikedOrder(trackIds: List<Long>) {
        trackIds.forEachIndexed { index, id -> setLikedPosition(id, index.toDouble()) }
    }
}

/** Una escucha por canción y momento. */
data class PlayTime(val trackId: Long, val startedAt: Long)
