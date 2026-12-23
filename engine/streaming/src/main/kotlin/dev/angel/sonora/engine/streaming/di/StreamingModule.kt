package dev.angel.sonora.engine.streaming.di

import android.content.Context
import dagger.Binds
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.repository.ArtistGenreSource
import dev.angel.sonora.core.domain.repository.ArtworkSearch
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LyricsRepository
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.SkipSegments
import dev.angel.sonora.core.domain.streaming.DownloadSpace
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.FlacWatch
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OfflineCovers
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.domain.streaming.ProviderDiagnostics
import dev.angel.sonora.core.domain.streaming.QualityOptionsFinder
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.core.domain.streaming.StartupLog
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.core.domain.streaming.TagLookup
import dev.angel.sonora.engine.streaming.artwork.OnlineArtworkSearch
import dev.angel.sonora.engine.streaming.catalog.DefaultOnlineCatalog
import dev.angel.sonora.engine.streaming.catalog.DefaultQualityOptionsFinder
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.chain.DefaultProviderDiagnostics
import dev.angel.sonora.engine.streaming.chain.HttpStreamProbe
import dev.angel.sonora.engine.streaming.chain.MemoryStartupLog
import dev.angel.sonora.engine.streaming.chain.SourcePolicySource
import dev.angel.sonora.engine.streaming.chain.SourcePolicyStore
import dev.angel.sonora.engine.streaming.chain.StreamChain
import dev.angel.sonora.engine.streaming.chain.StreamProbe
import dev.angel.sonora.engine.streaming.download.DeviceDownloadSpace
import dev.angel.sonora.engine.streaming.download.FlacWatchStore
import dev.angel.sonora.engine.streaming.download.MissingCoverFinder
import dev.angel.sonora.engine.streaming.download.OfflineCoverStore
import dev.angel.sonora.engine.streaming.download.WorkManagerDownloader
import dev.angel.sonora.engine.streaming.lyrics.ChainedLyricsRepository
import dev.angel.sonora.engine.streaming.lyrics.LrcLibProvider
import dev.angel.sonora.engine.streaming.lyrics.LyricsPlusProvider
import dev.angel.sonora.engine.streaming.lyrics.OnlineLyricsProvider
import dev.angel.sonora.engine.streaming.net.AndroidNetworkStatus
import dev.angel.sonora.engine.streaming.provider.AudiusProvider
import dev.angel.sonora.engine.streaming.provider.ConsentedYtDlpProvider
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinder
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider
import dev.angel.sonora.engine.streaming.provider.InnerTubeProvider
import dev.angel.sonora.engine.streaming.provider.InternetArchiveProvider
import dev.angel.sonora.engine.streaming.provider.JamendoProvider
import dev.angel.sonora.engine.streaming.provider.OwnedFlacProvider
import dev.angel.sonora.engine.streaming.similar.AcoustIdTagLookup
import dev.angel.sonora.engine.streaming.similar.CombinedSimilarArtists
import dev.angel.sonora.engine.streaming.similar.OnlineArtistGenres
import dev.angel.sonora.engine.streaming.video.SponsorBlockSegments
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.Cache
import okhttp3.OkHttpClient

/** Scope de la app para trabajo de streaming que no debe cancelarse con una pantalla. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class StreamingScope

// Un enlace por fuente y servicio: es la lista de lo que el módulo ofrece, no lógica que convenga partir.
@Suppress("TooManyFunctions")
@Module
@InstallIn(SingletonComponent::class)
abstract class StreamingBindings {
    @Binds
    abstract fun bindDownloadSpace(impl: DeviceDownloadSpace): DownloadSpace

    /** SponsorBlock para los videos de YouTube (función oculta). */
    @Binds
    abstract fun bindSkipSegments(impl: SponsorBlockSegments): SkipSegments

    @Binds
    @IntoSet
    abstract fun audius(impl: AudiusProvider): SourceProvider

    @Binds
    @IntoSet
    abstract fun jamendo(impl: JamendoProvider): SourceProvider

    @Binds
    @IntoSet
    abstract fun archive(impl: InternetArchiveProvider): SourceProvider

    @Binds
    abstract fun flacMusicFinder(impl: FlacMusicFinderProvider): FlacMusicFinder

    @Binds
    @IntoSet
    abstract fun ownedFlac(impl: OwnedFlacProvider): SourceProvider

    @Binds
    @IntoSet
    abstract fun ytDlp(impl: ConsentedYtDlpProvider): SourceProvider

    @Binds
    abstract fun sourcePolicy(impl: SourcePolicyStore): SourcePolicySource

    @Binds
    @IntoSet
    abstract fun innerTube(impl: InnerTubeProvider): SourceProvider

    @Binds
    abstract fun resolver(impl: StreamChain): StreamResolver

    @Binds
    abstract fun streamProbe(impl: HttpStreamProbe): StreamProbe

    @Binds
    abstract fun catalog(impl: DefaultOnlineCatalog): OnlineCatalog

    @Binds
    abstract fun diagnostics(impl: DefaultProviderDiagnostics): ProviderDiagnostics

    /** Lo que tarda en sonar cada canción en línea (solo en memoria), para "Reportar un problema". */
    @Binds
    abstract fun startupLog(impl: MemoryStartupLog): StartupLog

    @Binds
    abstract fun downloader(impl: WorkManagerDownloader): Downloader

    @Binds
    abstract fun offlineCovers(impl: OfflineCoverStore): OfflineCovers

    @Binds
    abstract fun networkStatus(impl: AndroidNetworkStatus): NetworkStatus

    @Binds
    abstract fun qualityOptions(impl: DefaultQualityOptionsFinder): QualityOptionsFinder

    @Binds
    abstract fun flacWatch(impl: FlacWatchStore): FlacWatch

    @Binds
    abstract fun similarArtists(impl: CombinedSimilarArtists): SimilarArtistsSource

    /** El género de un artista (Last.fm o iTunes) para la música sin etiqueta. */
    @Binds
    abstract fun artistGenres(impl: OnlineArtistGenres): ArtistGenreSource

    @Binds
    abstract fun tagLookup(impl: AcoustIdTagLookup): TagLookup

    @Binds
    abstract fun lyrics(impl: ChainedLyricsRepository): LyricsRepository

    @Binds
    @IntoSet
    abstract fun lrcLib(impl: LrcLibProvider): OnlineLyricsProvider

    @Binds
    @IntoSet
    abstract fun lyricsPlus(impl: LyricsPlusProvider): OnlineLyricsProvider

    @Binds
    abstract fun artworkSearch(impl: OnlineArtworkSearch): ArtworkSearch
}

@Module
@InstallIn(SingletonComponent::class)
object StreamingProviders {

    @Provides
    @Singleton
    fun okHttp(@ApplicationContext context: Context, config: StreamingConfig): OkHttpClient = OkHttpClient.Builder()
        // Respuestas de las APIs (tendencias, búsquedas) según sus cabeceras de caché; el audio usa otra caché.
        .cache(Cache(File(context.cacheDir, HTTP_CACHE_DIR), HTTP_CACHE_BYTES))
        .connectTimeout(config.requestTimeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        .readTimeout(config.requestTimeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        .callTimeout(config.requestTimeout.inWholeMilliseconds * 2, TimeUnit.MILLISECONDS)
        // Solo HTTPS: las redirecciones a HTTP se rechazan.
        .followSslRedirects(false)
        .build()

    private const val HTTP_CACHE_DIR = "http"
    private const val HTTP_CACHE_BYTES = 10L * 1024 * 1024

    @Provides
    @Singleton
    fun clock(): Clock = Clock { System.currentTimeMillis() }

    @Provides
    @Singleton
    fun sourcePolicyStore(
        @ApplicationContext context: Context,
        client: OkHttpClient,
        config: StreamingConfig,
        clock: Clock,
    ): SourcePolicyStore = SourcePolicyStore(File(context.noBackupFilesDir, "source-policy.json"), client, config, clock)

    /** En los archivos de la app, no en la caché: Android puede vaciar la caché cuando quiera. */
    @Provides
    @Singleton
    fun offlineCoverStore(
        @ApplicationContext context: Context,
        client: OkHttpClient,
        downloads: DownloadStore,
        network: NetworkStatus,
        settings: SettingsRepository,
        @StreamingScope scope: CoroutineScope,
        // Perezosa: buscar portadas arma todos los catálogos y esto se crea al abrir la app.
        search: Lazy<ArtworkSearch>,
        tracks: RemoteTrackRepository,
    ): OfflineCoverStore = OfflineCoverStore(
        directory = File(context.noBackupFilesDir, "portadas-descargas"),
        client = client,
        downloads = downloads,
        network = network,
        settings = settings,
        scope = scope,
        missing = MissingCoverFinder(search::get, tracks),
    )

    @Provides
    @Singleton
    @StreamingScope
    fun scope(): CoroutineScope = backgroundScope(Dispatchers.IO)
}
