package dev.angel.sonora.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import dev.angel.sonora.core.database.dao.PlaylistDao
import dev.angel.sonora.core.database.dao.QualityDao
import dev.angel.sonora.core.database.dao.QuickAccessDao
import dev.angel.sonora.core.database.dao.RecapDao
import dev.angel.sonora.core.database.dao.RecommenderDao
import dev.angel.sonora.core.database.dao.SignalDao
import dev.angel.sonora.core.database.dao.StreamingDao
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.database.dao.VideoHistoryDao
import dev.angel.sonora.core.database.dao.VideoTopicDao
import dev.angel.sonora.core.database.entity.AnalysisFailureEntity
import dev.angel.sonora.core.database.entity.ArtworkOverrideEntity
import dev.angel.sonora.core.database.entity.BanditArmEntity
import dev.angel.sonora.core.database.entity.DownloadEntity
import dev.angel.sonora.core.database.entity.FeedbackEntity
import dev.angel.sonora.core.database.entity.LyricsEntity
import dev.angel.sonora.core.database.entity.LyricsOffsetEntity
import dev.angel.sonora.core.database.entity.PlayEventEntity
import dev.angel.sonora.core.database.entity.PlaylistEntity
import dev.angel.sonora.core.database.entity.PlaylistRemovedEntity
import dev.angel.sonora.core.database.entity.PlaylistTrackEntity
import dev.angel.sonora.core.database.entity.ProviderEventEntity
import dev.angel.sonora.core.database.entity.QualityCheckEntity
import dev.angel.sonora.core.database.entity.QuickAccessPinEntity
import dev.angel.sonora.core.database.entity.ServedRecommendationEntity
import dev.angel.sonora.core.database.entity.TasteClusterEntity
import dev.angel.sonora.core.database.entity.TasteSeedEntity
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.database.entity.TrackFeaturesEntity
import dev.angel.sonora.core.database.entity.TrackFtsEntity
import dev.angel.sonora.core.database.entity.VideoHistoryEntity
import dev.angel.sonora.core.database.entity.VideoTopicEntity
import dev.angel.sonora.core.database.entity.VideoTopicVideoEntity

@Database(
    entities = [
        TrackEntity::class,
        TrackFtsEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        PlaylistRemovedEntity::class,
        PlayEventEntity::class,
        FeedbackEntity::class,
        DownloadEntity::class,
        ProviderEventEntity::class,
        LyricsEntity::class,
        LyricsOffsetEntity::class,
        TrackFeaturesEntity::class,
        AnalysisFailureEntity::class,
        TasteClusterEntity::class,
        TasteSeedEntity::class,
        BanditArmEntity::class,
        ServedRecommendationEntity::class,
        ArtworkOverrideEntity::class,
        VideoHistoryEntity::class,
        VideoTopicEntity::class,
        VideoTopicVideoEntity::class,
        QuickAccessPinEntity::class,
        QualityCheckEntity::class,
    ],
    version = SonoraDatabase.VERSION,
    exportSchema = true,
    // v2 (streaming), v3 (letras), v4 (recomendador), v5 (puntos de Automix), v6 (carátulas encontradas), v7 (orden
    // de "Me gusta"), v8 (nombre original de las canciones reconocidas), v9 (enlace de las listas importadas) y v10
    // (historial de videos) solo agregan tablas o columnas opcionales, así que Room genera las migraciones. La 12 es
    // igual a la 10 y salta la 11, que usó otra rama; esas y la 11 están en sonoraMigrations(). La 13 agrega los
    // fijados de Acceso rápido, la 14 cambia el índice de play_events por (trackId, startedAt), la 15 agrega en qué
    // tarjeta SD está cada canción, lo que se quitó de las listas enlazadas y el ajuste de la letra, la 16, lo que
    // "Mejorar calidad" encontró de cada canción, la 17, cuáles de las que reemplazó se borran solas, y la 18, de qué se
    // recomiendan videos: Room genera las seis.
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
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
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
    abstract fun videoTopicDao(): VideoTopicDao
    abstract fun quickAccessDao(): QuickAccessDao
    abstract fun qualityDao(): QualityDao

    companion object {
        const val NAME = "sonora.db"
        const val VERSION = 18
    }
}
