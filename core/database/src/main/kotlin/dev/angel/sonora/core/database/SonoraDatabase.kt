package dev.angel.sonora.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import dev.angel.sonora.core.database.dao.PlaylistDao
import dev.angel.sonora.core.database.dao.QuickAccessDao
import dev.angel.sonora.core.database.dao.RecapDao
import dev.angel.sonora.core.database.dao.RecommenderDao
import dev.angel.sonora.core.database.dao.SignalDao
import dev.angel.sonora.core.database.dao.StreamingDao
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.database.dao.VideoHistoryDao
import dev.angel.sonora.core.database.entity.AnalysisFailureEntity
import dev.angel.sonora.core.database.entity.ArtworkOverrideEntity
import dev.angel.sonora.core.database.entity.BanditArmEntity
import dev.angel.sonora.core.database.entity.DownloadEntity
import dev.angel.sonora.core.database.entity.FeedbackEntity
import dev.angel.sonora.core.database.entity.LyricsEntity
import dev.angel.sonora.core.database.entity.PlayEventEntity
import dev.angel.sonora.core.database.entity.PlaylistEntity
import dev.angel.sonora.core.database.entity.PlaylistTrackEntity
import dev.angel.sonora.core.database.entity.ProviderEventEntity
import dev.angel.sonora.core.database.entity.QuickAccessPinEntity
import dev.angel.sonora.core.database.entity.ServedRecommendationEntity
import dev.angel.sonora.core.database.entity.TasteClusterEntity
import dev.angel.sonora.core.database.entity.TasteSeedEntity
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.database.entity.TrackFeaturesEntity
import dev.angel.sonora.core.database.entity.TrackFtsEntity
import dev.angel.sonora.core.database.entity.VideoHistoryEntity

@Database(
    entities = [
        TrackEntity::class,
        TrackFtsEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        PlayEventEntity::class,
        FeedbackEntity::class,
        DownloadEntity::class,
        ProviderEventEntity::class,
        LyricsEntity::class,
        TrackFeaturesEntity::class,
        AnalysisFailureEntity::class,
        TasteClusterEntity::class,
        TasteSeedEntity::class,
        BanditArmEntity::class,
        ServedRecommendationEntity::class,
        ArtworkOverrideEntity::class,
        VideoHistoryEntity::class,
        QuickAccessPinEntity::class,
    ],
    version = 11,
    exportSchema = true,
    // v2 (streaming), v3 (letras), v4 (recomendador), v5 (puntos de Automix), v6 (carátulas encontradas), v7 (orden
    // de "Me gusta"), v8 (nombre original de las canciones reconocidas), v9 (enlace de las listas importadas), v10
    // (historial de videos) y v11 (fijados de Acceso rápido) solo agregan tablas o columnas opcionales, así que Room
    // genera las migraciones.
    autoMigrations = [
        AutoMigration(
            from = 1,
            to = 2,
        ), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
    ],
)
abstract class SonoraDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun signalDao(): SignalDao
    abstract fun streamingDao(): StreamingDao
    abstract fun recommenderDao(): RecommenderDao
    abstract fun recapDao(): RecapDao
    abstract fun videoHistoryDao(): VideoHistoryDao
    abstract fun quickAccessDao(): QuickAccessDao

    companion object {
        const val NAME = "sonora.db"
    }
}
