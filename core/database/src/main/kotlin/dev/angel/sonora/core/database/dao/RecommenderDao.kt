package dev.angel.sonora.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import dev.angel.sonora.core.database.TrackQueries
import dev.angel.sonora.core.database.entity.AnalysisFailureEntity
import dev.angel.sonora.core.database.entity.BanditArmEntity
import dev.angel.sonora.core.database.entity.PlayEventEntity
import dev.angel.sonora.core.database.entity.ServedRecommendationEntity
import dev.angel.sonora.core.database.entity.TasteClusterEntity
import dev.angel.sonora.core.database.entity.TasteSeedEntity
import dev.angel.sonora.core.database.entity.TrackFeaturesEntity
import dev.angel.sonora.core.database.entity.TrackRow
import kotlinx.coroutines.flow.Flow

/** Cuántas caben en una consulta. */
private const val SERVED_CHUNK = 500

/** Características de audio, perfil de gusto y bandido del recomendador. */
@Dao
interface RecommenderDao {
    @Query("SELECT * FROM track_features")
    suspend fun allFeatures(): List<TrackFeaturesEntity>

    @Query("SELECT * FROM track_features WHERE trackId = :trackId")
    suspend fun features(trackId: Long): TrackFeaturesEntity?

    @Upsert
    suspend fun upsertFeatures(features: TrackFeaturesEntity)

    @Query("DELETE FROM analysis_failures WHERE trackId = :trackId")
    suspend fun clearFailure(trackId: Long)

    @Transaction
    suspend fun saveFeatures(features: TrackFeaturesEntity) {
        upsertFeatures(features)
        clearFailure(features.trackId)
    }

    @Query("DELETE FROM analysis_failures")
    suspend fun clearFailures()

    @Query("SELECT * FROM analysis_failures WHERE trackId = :trackId")
    suspend fun failure(trackId: Long): AnalysisFailureEntity?

    @Upsert
    suspend fun upsertFailure(failure: AnalysisFailureEntity)

    @Query("DELETE FROM analysis_failures WHERE trackId = :trackId")
    suspend fun deleteFailure(trackId: Long)

    /** Canciones en el teléfono (locales o descargadas) sin características de esta versión ni fallos agotados. */
    @Query(
        "SELECT ${TrackQueries.ROW} FROM tracks t LEFT JOIN feedback f ON f.trackId = t.id ${TrackQueries.JOIN_FILE} " +
            "WHERE ${TrackQueries.IN_LIBRARY} " +
            "AND NOT EXISTS(SELECT 1 FROM track_features tf WHERE tf.trackId = t.id AND tf.version = :version) " +
            "AND NOT EXISTS(SELECT 1 FROM analysis_failures af WHERE af.trackId = t.id AND af.version = :version " +
            "AND af.attempts >= :maxAttempts) " +
            "ORDER BY t.dateAdded DESC LIMIT :limit",
    )
    suspend fun pending(version: Int, maxAttempts: Int, limit: Int): List<TrackRow>

    /** Canciones en línea que ya sonaron (y no están descargadas) sin características: se analiza un trozo del stream. */
    @Query(
        "SELECT ${TrackQueries.ROW} FROM tracks t LEFT JOIN feedback f ON f.trackId = t.id ${TrackQueries.JOIN_FILE} " +
            "WHERE t.source != 'local' AND NOT ${TrackQueries.IN_LIBRARY} " +
            "AND EXISTS(SELECT 1 FROM play_events e WHERE e.trackId = t.id) " +
            "AND NOT EXISTS(SELECT 1 FROM track_features tf WHERE tf.trackId = t.id AND tf.version = :version) " +
            "AND NOT EXISTS(SELECT 1 FROM analysis_failures af WHERE af.trackId = t.id AND af.version = :version " +
            "AND af.attempts >= :maxAttempts) " +
            "ORDER BY (SELECT MAX(e.startedAt) FROM play_events e WHERE e.trackId = t.id) DESC LIMIT :limit",
    )
    suspend fun pendingPlayedOnline(version: Int, maxAttempts: Int, limit: Int): List<TrackRow>

    @Query(
        "SELECT COUNT(*) FROM tracks t WHERE ${TrackQueries.IN_LIBRARY}",
    )
    fun observeLibraryCount(): Flow<Int>

    /** Solo las del teléfono: las canciones en línea analizadas no cuentan para "X de N" (N es la biblioteca). */
    @Query(
        "SELECT COUNT(*) FROM track_features tf JOIN tracks t ON t.id = tf.trackId " +
            "WHERE tf.version = :version AND ${TrackQueries.IN_LIBRARY}",
    )
    fun observeAnalyzedCount(version: Int): Flow<Int>

    @Query(
        "SELECT COUNT(*) FROM analysis_failures af JOIN tracks t ON t.id = af.trackId " +
            "WHERE af.version = :version AND af.attempts >= :maxAttempts AND ${TrackQueries.IN_LIBRARY}",
    )
    fun observeFailedCount(version: Int, maxAttempts: Int): Flow<Int>

    @Query("SELECT * FROM taste_clusters ORDER BY weight DESC")
    suspend fun clusters(): List<TasteClusterEntity>

    @Query("SELECT * FROM taste_clusters ORDER BY weight DESC")
    fun observeClusters(): Flow<List<TasteClusterEntity>>

    @Query("DELETE FROM taste_clusters")
    suspend fun deleteClusters()

    @Insert
    suspend fun insertClusters(clusters: List<TasteClusterEntity>)

    @Transaction
    suspend fun replaceClusters(clusters: List<TasteClusterEntity>) {
        deleteClusters()
        insertClusters(clusters)
    }

    @Query("SELECT * FROM taste_seeds ORDER BY id")
    suspend fun seeds(): List<TasteSeedEntity>

    @Query("SELECT * FROM taste_seeds ORDER BY id")
    fun observeSeeds(): Flow<List<TasteSeedEntity>>

    @Query("DELETE FROM taste_seeds")
    suspend fun deleteSeeds()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSeeds(seeds: List<TasteSeedEntity>)

    @Transaction
    suspend fun replaceSeeds(seeds: List<TasteSeedEntity>) {
        deleteSeeds()
        insertSeeds(seeds)
    }

    @Query("SELECT * FROM bandit_arms")
    suspend fun arms(): List<BanditArmEntity>

    @Query("SELECT * FROM bandit_arms WHERE arm = :arm")
    suspend fun arm(arm: String): BanditArmEntity?

    @Upsert
    suspend fun upsertArm(arm: BanditArmEntity)

    @Upsert
    suspend fun upsertServed(served: List<ServedRecommendationEntity>)

    @Query("SELECT id FROM tracks WHERE id IN (:ids)")
    suspend fun existing(ids: List<Long>): List<Long>

    /** Una canción que se borró mientras se armaba la mezcla se salta: por ella sola fallaba todo lo recomendado. */
    @Transaction
    suspend fun saveServed(served: List<ServedRecommendationEntity>) {
        served.chunked(SERVED_CHUNK).forEach { some ->
            val there = existing(some.map { it.trackId }).toSet()
            upsertServed(some.filter { it.trackId in there })
        }
    }

    @Query("SELECT * FROM served_recommendations WHERE trackId = :trackId")
    suspend fun served(trackId: Long): ServedRecommendationEntity?

    @Query("SELECT * FROM served_recommendations WHERE servedAt >= :sinceMs ORDER BY servedAt DESC")
    suspend fun servedSince(sinceMs: Long): List<ServedRecommendationEntity>

    @Query("DELETE FROM served_recommendations")
    suspend fun deleteServed()

    @Query("DELETE FROM bandit_arms")
    suspend fun deleteArms()

    @Transaction
    suspend fun clearProfile() {
        deleteClusters()
        deleteSeeds()
        deleteArms()
        deleteServed()
    }

    @Query("SELECT * FROM play_events WHERE startedAt >= :sinceMs ORDER BY startedAt")
    suspend fun playEventsSince(sinceMs: Long): List<PlayEventEntity>

    @Query("SELECT COUNT(*) FROM play_events")
    fun observePlayEventCount(): Flow<Int>

    @Query("SELECT trackId, MIN(addedAt) AS at FROM playlist_tracks GROUP BY trackId")
    suspend fun playlistAdds(): List<TrackTime>

    @Query("SELECT trackId, createdAt AS at FROM downloads WHERE state = 'DONE'")
    suspend fun downloads(): List<TrackTime>

    @Query("SELECT trackId, type, at FROM feedback")
    suspend fun feedback(): List<FeedbackRow>

    @Query("DELETE FROM play_events")
    suspend fun deletePlayEvents()
}

data class TrackTime(val trackId: Long, val at: Long)

data class FeedbackRow(val trackId: Long, val type: String, val at: Long)
