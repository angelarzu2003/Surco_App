package dev.angel.sonora.core.data.quality

import dev.angel.sonora.core.data.di.ApplicationScope
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.QualityDao
import dev.angel.sonora.core.database.entity.QualityCheckEntity
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.FormatRequest
import dev.angel.sonora.core.domain.streaming.ImprovableSong
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.QualityImprover
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.QualityReview
import dev.angel.sonora.core.domain.streaming.ReviewStatus
import dev.angel.sonora.core.domain.streaming.VersionDownload
import dev.angel.sonora.core.domain.streaming.canImprove
import dev.angel.sonora.core.domain.streaming.versionDownload
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Junta lo que ya se sabe de cada canción, el trabajo de fondo que busca y las descargas. */
@Singleton
class DefaultQualityImprover @Inject constructor(
    private val dao: QualityDao,
    private val work: QualityReviewWork,
    private val request: ReviewRequest,
    private val swapper: VersionSwapper,
    private val replaced: ReplacedFiles,
    private val settings: SettingsRepository,
    private val analysis: QualityAnalysis,
    private val network: NetworkStatus,
    downloads: DownloadStore,
    downloader: Downloader,
    @IoDispatcher private val io: CoroutineDispatcher,
    @ApplicationScope private val scope: CoroutineScope,
) : QualityImprover {
    private var watching: Job? = null

    private val wifiOnly: Flow<Boolean> = settings.settings.map { it.streaming.downloadOnWifiOnly }.distinctUntilChanged()

    /** La biblioteca con sus calidades; se lee mientras la pantalla esté abierta. */
    private val library: Flow<List<QualitySong>> = dao.observeSongs()
        .conflate()
        .map { rows -> rows.map { it.toSong() } }
        .flowOn(io)
        .keepTrying(ErrorCode.LIBRARY_BETTER_VERSION)
        .onStart { scope.launch { analysis.readMissingFormats() } }
        .shareIn(scope, SharingStarted.WhileSubscribed(STOP_AFTER_MS, replayExpirationMillis = 0), replay = 1)

    private val status: Flow<ReviewStatus> =
        combine(work.phase, network.canStream, network.isMetered, wifiOnly) { phase, online, metered, wifiOnly ->
            reviewStatus(phase, online = online && !(wifiOnly && metered))
        }.distinctUntilChanged()

    override val review: Flow<QualityReview> = combine(library, status, analysis.current) { library, status, current ->
        val songs = library.withoutLeftovers()
        val pending = songs.filter { it.level.canImprove }
        QualityReview(
            levels = songs.groupingBy { it.level }.eachCount(),
            total = pending.size,
            reviewed = pending.count { it.reviewed },
            status = status,
            current = current.takeIf { status == ReviewStatus.RUNNING },
        )
    }.distinctUntilChanged().flowOn(io)

    override val songs: Flow<List<ImprovableSong>> =
        combine(library, downloads.observeAll(), downloader.formatRequests) { library, downloads, requests ->
            val files = downloads.associateBy { it.track.id }
            val asked = requests.associateBy { it.trackId }
            library.withoutLeftovers()
                .filter { it.options.isNotEmpty() }
                .sortedWith(WORST_FIRST)
                .map { ImprovableSong(it.track, it.options, it.check?.version(files, asked)) }
        }.distinctUntilChanged().flowOn(io)

    override val leftovers: Flow<List<Track>> =
        library.map { songs -> songs.leftovers().filter { it.check?.autoDelete == false }.map { it.track } }
            .distinctUntilChanged()
            .flowOn(io)

    override suspend fun analyze(again: Boolean) {
        if (again) {
            withContext(io) {
                dao.forgetWithoutVersions()
                dao.retryHalfway()
            }
        }
        request.start()
        work.schedule(wifiOnly.first())
    }

    override suspend fun pause() {
        request.pause()
        work.cancel()
    }

    override suspend fun resume(newSongs: Boolean) = withContext(io) {
        val wanted = request.unfinished || (newSongs && !request.paused)
        if (wanted && !network.downloadedOnly.first()) {
            request.start()
            work.resume(wifiOnly.first())
        }
    }

    override fun improve(choices: Map<TrackId, QualityOption>) {
        scope.launch(io) { swapper.request(choices) }
    }

    override fun start() {
        if (watching != null) return
        watching = scope.launch(io) {
            launch { swapper.watch() }
            launch { replaced.watch() }
            launch { nullOnFault(ErrorCode.LIBRARY_TAGS) { analysis.readMissingFormats() } }
            // Al apagar "Solo descargadas" sigue lo que se había quedado sin empezar.
            launch { network.downloadedOnly.drop(1).keepTrying(ErrorCode.LIBRARY_BETTER_VERSION).collect { resume() } }
            // Con otra regla de Wi-Fi, lo que estaba esperando empieza (o espera) según la nueva.
            wifiOnly.drop(1).keepTrying(ErrorCode.LIBRARY_BETTER_VERSION).collect { only ->
                if (work.phase.first() != WorkPhase.STOPPED) work.schedule(only)
            }
        }
    }

    private companion object {
        const val STOP_AFTER_MS = 5_000L
        val WORST_FIRST = compareByDescending<QualitySong> { it.level.ordinal }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.track.title }
    }
}

/** Cómo va la versión que se pidió; null si no se ha pedido ninguna. */
private fun QualityCheckEntity.version(files: Map<TrackId, Download>, asked: Map<TrackId, FormatRequest>): VersionDownload? {
    val new = newTrackId?.let(::TrackId) ?: return null
    val version = versionDownload(files[new], asked[new])
    // La misma canción en otro formato: hasta que baje, lo que está completo es el archivo de antes.
    return version.takeUnless { new.value == trackId && it == VersionDownload.Done }
}

/** Recién pedida y con red (WAITING) empieza en un momento: se ve ya como trabajando. */
internal fun reviewStatus(phase: WorkPhase, online: Boolean): ReviewStatus = when {
    phase == WorkPhase.STOPPED -> ReviewStatus.STOPPED
    phase == WorkPhase.RUNNING -> ReviewStatus.RUNNING
    !online -> ReviewStatus.WAITING_NETWORK
    phase == WorkPhase.RESTING -> ReviewStatus.RESTING
    else -> ReviewStatus.RUNNING
}
