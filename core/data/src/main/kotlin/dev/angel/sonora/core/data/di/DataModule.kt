package dev.angel.sonora.core.data.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.data.backup.AutoBackup
import dev.angel.sonora.core.data.backup.FileLibraryBackup
import dev.angel.sonora.core.data.backup.SonoraDataFolder
import dev.angel.sonora.core.data.history.RoomPlaybackHistoryRepository
import dev.angel.sonora.core.data.history.RoomRecapRepository
import dev.angel.sonora.core.data.importer.DefaultServiceExportImporter
import dev.angel.sonora.core.data.library.MediaStoreLibraryScanner
import dev.angel.sonora.core.data.library.RoomBlockedArtists
import dev.angel.sonora.core.data.library.RoomLibraryRepository
import dev.angel.sonora.core.data.online.RoomDownloadStore
import dev.angel.sonora.core.data.online.RoomLyricsCache
import dev.angel.sonora.core.data.online.RoomLyricsOffsets
import dev.angel.sonora.core.data.online.RoomProviderHealthStore
import dev.angel.sonora.core.data.online.RoomRemoteTrackRepository
import dev.angel.sonora.core.data.playlist.ContentPlaylistTransfer
import dev.angel.sonora.core.data.playlist.DefaultPlaylistLinkImporter
import dev.angel.sonora.core.data.playlist.FilePlaylistCoverStore
import dev.angel.sonora.core.data.playlist.PlaylistSync
import dev.angel.sonora.core.data.playlist.RoomPlaylistRepository
import dev.angel.sonora.core.data.playlist.UnfinishedPlaylists
import dev.angel.sonora.core.data.problems.FileProblemLog
import dev.angel.sonora.core.data.recommendation.RoomSignalStore
import dev.angel.sonora.core.data.recommendation.RoomTasteStore
import dev.angel.sonora.core.data.recommendation.RoomTrackFeaturesStore
import dev.angel.sonora.core.data.settings.DataStoreSettingsRepository
import dev.angel.sonora.core.data.video.RoomVideoHistory
import dev.angel.sonora.core.data.video.RoomVideoTopics
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.config.PlaybackConfig
import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.recommendation.SignalStore
import dev.angel.sonora.core.domain.recommendation.TasteStore
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.repository.AutoBackupControl
import dev.angel.sonora.core.domain.repository.BlockedArtists
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryBackup
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.LyricsCache
import dev.angel.sonora.core.domain.repository.LyricsOffsets
import dev.angel.sonora.core.domain.repository.PlaybackHistoryRepository
import dev.angel.sonora.core.domain.repository.PlaylistCoverStore
import dev.angel.sonora.core.domain.repository.PlaylistLinkImporter
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.PlaylistTransfer
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.ProviderHealthStore
import dev.angel.sonora.core.domain.repository.RecapRepository
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.repository.SearchHistoryRepository
import dev.angel.sonora.core.domain.repository.ServiceExportImporter
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.domain.repository.VideoHistory
import dev.angel.sonora.core.domain.repository.VideoTopics
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindingsModule {
    @Binds
    abstract fun bindLibraryRepository(impl: RoomLibraryRepository): LibraryRepository

    @Binds
    abstract fun bindLibraryScanner(impl: MediaStoreLibraryScanner): LibraryScanner

    @Binds
    abstract fun bindPlaylistRepository(impl: RoomPlaylistRepository): PlaylistRepository

    @Binds
    abstract fun bindPlaybackHistoryRepository(impl: RoomPlaybackHistoryRepository): PlaybackHistoryRepository

    @Binds
    abstract fun bindRecapRepository(impl: RoomRecapRepository): RecapRepository

    @Binds
    abstract fun bindSettingsRepository(impl: DataStoreSettingsRepository): SettingsRepository

    @Binds
    abstract fun bindPlaylistCoverStore(impl: FilePlaylistCoverStore): PlaylistCoverStore

    @Binds
    abstract fun bindRemoteTrackRepository(impl: RoomRemoteTrackRepository): RemoteTrackRepository

    @Binds
    abstract fun bindDownloadStore(impl: RoomDownloadStore): DownloadStore

    @Binds
    abstract fun bindProviderHealthStore(impl: RoomProviderHealthStore): ProviderHealthStore

    @Binds
    abstract fun bindLyricsCache(impl: RoomLyricsCache): LyricsCache

    @Binds
    abstract fun bindTrackFeaturesStore(impl: RoomTrackFeaturesStore): TrackFeaturesStore

    @Binds
    abstract fun bindSignalStore(impl: RoomSignalStore): SignalStore

    @Binds
    abstract fun bindTasteStore(impl: RoomTasteStore): TasteStore
}

/** Lo que recuerda la pestaña Videos. */
@Module
@InstallIn(SingletonComponent::class)
abstract class VideoBindingsModule {
    @Binds
    abstract fun bindVideoHistory(impl: RoomVideoHistory): VideoHistory

    @Binds
    abstract fun bindVideoTopics(impl: RoomVideoTopics): VideoTopics
}

@Module
@InstallIn(SingletonComponent::class)
object DataProvidersModule {
    @Provides
    @Singleton
    fun provideLibraryConfig(): LibraryConfig = LibraryConfig()

    @Provides
    @Singleton
    fun providePlaybackConfig(): PlaybackConfig = PlaybackConfig()

    @Provides
    @Singleton
    fun provideResilienceConfig(): ResilienceConfig = ResilienceConfig()

    @Provides
    @Singleton
    fun provideRecommenderConfig(): RecommenderConfig = RecommenderConfig()

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope = backgroundScope(Dispatchers.Default)
}

/** Historial de búsquedas, archivos de listas, carpeta Sonora y Acceso rápido (Fase 7, ADR 0029 y 0031). */
@Module
@InstallIn(SingletonComponent::class)
abstract class UserDataBindingsModule {
    @Binds
    abstract fun bindLyricsOffsets(impl: RoomLyricsOffsets): LyricsOffsets

    @Binds
    abstract fun bindPlaylistTransfer(impl: ContentPlaylistTransfer): PlaylistTransfer

    @Binds
    abstract fun bindPlaylistLinkImporter(impl: DefaultPlaylistLinkImporter): PlaylistLinkImporter

    @Binds
    abstract fun bindUnfinishedPlaylists(impl: PlaylistSync): UnfinishedPlaylists

    @Binds
    abstract fun bindServiceExportImporter(impl: DefaultServiceExportImporter): ServiceExportImporter

    @Binds
    abstract fun bindLibraryBackup(impl: FileLibraryBackup): LibraryBackup

    @Binds
    abstract fun bindAutoBackup(impl: AutoBackup): AutoBackupControl

    @Binds
    abstract fun bindProblemLog(impl: FileProblemLog): ProblemLog

    @Binds
    abstract fun bindUserDataFolder(impl: SonoraDataFolder): UserDataFolder

    @Binds
    abstract fun bindBlockedArtists(impl: RoomBlockedArtists): BlockedArtists

    @Binds
    abstract fun bindSearchHistoryRepository(impl: DataStoreSettingsRepository): SearchHistoryRepository
}
