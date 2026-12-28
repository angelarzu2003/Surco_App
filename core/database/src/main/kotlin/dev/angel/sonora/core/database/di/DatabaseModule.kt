package dev.angel.sonora.core.database.di

import android.content.Context
import android.database.SQLException
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.database.SonoraDatabase
import dev.angel.sonora.core.database.cipher.DeferredOpenHelperFactory
import dev.angel.sonora.core.database.cipher.LostLibrary
import dev.angel.sonora.core.database.cipher.RawKeyMigration
import dev.angel.sonora.core.database.cipher.UnreadableDatabase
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
import dev.angel.sonora.core.database.sonoraMigrations
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.security.AeadProvider
import dev.angel.sonora.core.security.PassphraseVault
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    /** La clave de la base vive fuera de los respaldos (noBackupFilesDir), cifrada con el Keystore. */
    private const val PASSPHRASE_FILE = "sonora_db.key"
    private const val SQLCIPHER_LIBRARY = "sqlcipher"

    /** Marca de que la base ya usa la clave cruda (ver RawKeyMigration). */
    private const val RAW_KEY_MARKER = "sonora_db.rawkey"

    /** Las consultas a la vez que Room usa de fábrica. */
    private const val QUERIES_AT_ONCE = 4

    /**
     * Room vigila los cambios de la base en un alcance propio donde nadie atrapa los errores: con el teléfono lleno, abrir
     * Biblioteca cerraba la app. En este se anotan y ya; la pantalla lo intenta otra vez.
     */
    internal fun <T : RoomDatabase> RoomDatabase.Builder<T>.withQuietBackground(): RoomDatabase.Builder<T> =
        setQueryCoroutineContext(backgroundScope(Dispatchers.IO.limitedParallelism(QUERIES_AT_ONCE)).coroutineContext)

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context, aeadProvider: AeadProvider): SonoraDatabase {
        val database = context.getDatabasePath(SonoraDatabase.NAME)
        val lost = LostLibrary(context)
        val migration = RawKeyMigration(database, File(context.noBackupFilesDir, RAW_KEY_MARKER))
        val setAsideDamaged = { error: SQLException ->
            migration.isSure.also { sure ->
                if (sure) {
                    Faults.note(ErrorCode.DATA_LOST, error)
                    UnreadableDatabase.setAside(database, lost)
                }
            }
        }
        val factory = DeferredOpenHelperFactory(setAsideDamaged) {
            System.loadLibrary(SQLCIPHER_LIBRARY)
            val vault = PassphraseVault(File(context.noBackupFilesDir, PASSPHRASE_FILE), { aeadProvider.aead })
            val result = vault.getOrCreate()
            val fresh = result is PassphraseVault.Result.Created
            // Clave nueva: una base anterior (sin cifrar o con una clave perdida) no se puede abrir; se aparta, no se borra.
            if (fresh) UnreadableDatabase.setAside(database, lost)
            SupportOpenHelperFactory(migration.keyFor(result.passphrase, fresh))
        }
        return Room.databaseBuilder(context, SonoraDatabase::class.java, SonoraDatabase.NAME)
            .openHelperFactory(factory)
            .addMigrations(*sonoraMigrations(context))
            .withQuietBackground()
            .build()
    }

    @Provides
    fun provideTrackDao(db: SonoraDatabase): TrackDao = db.trackDao()

    @Provides
    fun providePlaylistDao(db: SonoraDatabase): PlaylistDao = db.playlistDao()

    @Provides
    fun provideQuickAccessDao(db: SonoraDatabase): QuickAccessDao = db.quickAccessDao()

    @Provides
    fun provideSignalDao(db: SonoraDatabase): SignalDao = db.signalDao()

    @Provides
    fun provideStreamingDao(db: SonoraDatabase): StreamingDao = db.streamingDao()

    @Provides
    fun provideRecommenderDao(db: SonoraDatabase): RecommenderDao = db.recommenderDao()

    @Provides
    fun provideRecapDao(db: SonoraDatabase): RecapDao = db.recapDao()

    @Provides
    fun provideQualityDao(db: SonoraDatabase): QualityDao = db.qualityDao()
}

/** Lo que recuerda la pestaña Videos. */
@Module
@InstallIn(SingletonComponent::class)
object VideoDaosModule {
    @Provides
    fun provideVideoHistoryDao(db: SonoraDatabase): VideoHistoryDao = db.videoHistoryDao()

    @Provides
    fun provideVideoTopicDao(db: SonoraDatabase): VideoTopicDao = db.videoTopicDao()
}
