package dev.angel.sonora.core.testing

import android.content.IntentSender
import androidx.paging.PagingData
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.ErrorReason
import dev.angel.sonora.core.domain.model.AddToPlaylistResult
import dev.angel.sonora.core.domain.model.AlbumSummary
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.ArtistSummary
import dev.angel.sonora.core.domain.model.AudioEffectsSettings
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.GenreSummary
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.OnlineSearchResults
import dev.angel.sonora.core.domain.model.PerformanceMode
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.PlaybackProgress
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistEntry
import dev.angel.sonora.core.domain.model.PlaylistFormat
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.PlaylistSnapshot
import dev.angel.sonora.core.domain.model.ProviderEvent
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QueueItem
import dev.angel.sonora.core.domain.model.RecommendationSettings
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.ResolvedStream
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.SearchResults
import dev.angel.sonora.core.domain.model.SentAudio
import dev.angel.sonora.core.domain.model.SleepTimer
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSort
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.playback.AudioInsights
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import dev.angel.sonora.core.domain.playback.AudioSpectrum
import dev.angel.sonora.core.domain.playback.PlayQueue
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.playback.PlaybackInsights
import dev.angel.sonora.core.domain.playback.SkippedSong
import dev.angel.sonora.core.domain.repository.AppNotes
import dev.angel.sonora.core.domain.repository.ArtworkFixState
import dev.angel.sonora.core.domain.repository.ArtworkFixer
import dev.angel.sonora.core.domain.repository.ArtworkLookup
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.LyricsOffsets
import dev.angel.sonora.core.domain.repository.LyricsRepository
import dev.angel.sonora.core.domain.repository.PlaylistCoverStore
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.PlaylistTransfer
import dev.angel.sonora.core.domain.repository.ProblemCount
import dev.angel.sonora.core.domain.repository.ProblemEntry
import dev.angel.sonora.core.domain.repository.ProviderHealthStore
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.repository.SearchHistoryRepository
import dev.angel.sonora.core.domain.repository.SelfCheck
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.FormatRequest
import dev.angel.sonora.core.domain.streaming.ImprovableSong
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.domain.streaming.QualityImprover
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.QualityReview
import dev.angel.sonora.core.domain.streaming.ReviewStatus
import dev.angel.sonora.core.domain.streaming.StreamResolver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Biblioteca en memoria. Las pruebas cambian [tracks], [mostPlayed], etc. y los flujos emiten. */
class FakeLibraryRepository : LibraryRepository {
    val tracks = MutableStateFlow<List<Track>>(emptyList())

    /** Canciones guardadas que no están en la biblioteca (en línea sin descargar): solo las ve getTracks. */
    val extra = MutableStateFlow<List<Track>>(emptyList())
    val mostPlayed = MutableStateFlow<List<Track>>(emptyList())
    val recentlyPlayed = MutableStateFlow<List<Track>>(emptyList())
    val feedback = MutableStateFlow<Map<TrackId, Feedback>>(emptyMap())
    val searchQueries = mutableListOf<String>()

    override fun observeTracks(filter: TrackFilter, sort: TrackSort): Flow<List<Track>> = tracks
    override fun pageTracks(filter: TrackFilter, sort: TrackSort): Flow<PagingData<Track>> = tracks.map { PagingData.from(it) }
    override fun observeTrack(id: TrackId): Flow<Track?> = tracks.map { list -> list.firstOrNull { it.id == id } }
    override fun observeAlbums(): Flow<List<AlbumSummary>> = flowOf(emptyList())
    override fun observeArtists(): Flow<List<ArtistSummary>> = flowOf(emptyList())
    override fun observeGenres(): Flow<List<GenreSummary>> = flowOf(emptyList())
    override fun observeFolders(): Flow<List<FolderSummary>> = flowOf(emptyList())
    override fun observeAlbum(albumId: Long): Flow<AlbumSummary?> = flowOf(null)
    override fun observeRecentlyAdded(limit: Int): Flow<List<Track>> = tracks.map { it.take(limit) }
    override fun observeRecentlyPlayed(limit: Int): Flow<List<Track>> = recentlyPlayed
    override fun observeMostPlayed(limit: Int): Flow<List<Track>> = mostPlayed
    override fun observeTrackCount(): Flow<Int> = tracks.map { it.size }
    override suspend fun getTracks(ids: List<TrackId>): List<Track> =
        ids.mapNotNull { id -> (tracks.value + extra.value).firstOrNull { it.id == id } }

    override suspend fun search(query: String): SearchResults {
        searchQueries += query
        val matches = tracks.value.filter { query.isNotBlank() && it.title.contains(query, ignoreCase = true) }
        return SearchResults(query, matches, emptyList(), emptyList(), emptyList())
    }

    /** Búsquedas con un error y cómo se escriben según la biblioteca. */
    var spelled: Map<String, String> = emptyMap()

    override suspend fun searchSimilar(query: String, strict: Boolean): SearchResults =
        spelled[query]?.let { search(it).copy(query = query, similarTo = it) } ?: SearchResults.empty(query)

    override suspend fun setLiked(id: TrackId, liked: Boolean) = setFeedback(id, if (liked) Feedback.LIKE else null)
    override suspend fun likeAll(ids: List<TrackId>) = ids.forEach { setLiked(it, true) }
    override suspend fun moveLiked(id: TrackId, toIndex: Int) = tracks.update { list ->
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) list else list.toMutableList().apply { add(toIndex.coerceIn(0, lastIndex), removeAt(from)) }
    }
    override fun observeFeedback(id: TrackId): Flow<Feedback?> = feedback.map { it[id] }
    override suspend fun setFeedback(id: TrackId, feedback: Feedback?) {
        this.feedback.update { if (feedback == null) it - id else it + (id to feedback) }
    }
}

class FakePlaylistRepository : PlaylistRepository {
    val playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val covers = mutableMapOf<PlaylistId, String?>()

    /** Las canciones agregadas a cada lista, en orden. */
    val added = mutableMapOf<PlaylistId, List<TrackId>>()

    override fun observePlaylists(): Flow<List<Playlist>> = playlists
    override fun observePlaylist(id: PlaylistId): Flow<Playlist?> = playlists.map { list -> list.firstOrNull { it.id == id } }
    override fun observeEntries(id: PlaylistId): Flow<List<PlaylistEntry>> = flowOf(emptyList())
    override suspend fun getEntries(id: PlaylistId): List<PlaylistEntry> = emptyList()
    override suspend fun create(name: String, description: String): PlaylistId {
        val id = PlaylistId((playlists.value.maxOfOrNull { it.id.value } ?: 0) + 1)
        playlists.update { it + testPlaylist(id.value, name) }
        return id
    }
    override suspend fun update(id: PlaylistId, name: String, description: String) = Unit
    override suspend fun setSource(id: PlaylistId, sourceUrl: String?) =
        playlists.update { list -> list.map { if (it.id == id) it.copy(sourceUrl = sourceUrl) else it } }
    override suspend fun setCover(id: PlaylistId, coverUri: String?) {
        covers[id] = coverUri
    }
    override suspend fun delete(id: PlaylistId): PlaylistSnapshot? = null
    override suspend fun restore(snapshot: PlaylistSnapshot) = Unit
    override suspend fun addTracks(id: PlaylistId, trackIds: List<TrackId>, allowDuplicates: Boolean): AddToPlaylistResult {
        val repeated = if (allowDuplicates) emptySet() else trackIds.intersect(added[id].orEmpty().toSet())
        if (repeated.isNotEmpty()) return AddToPlaylistResult.Duplicates(repeated)
        added[id] = added[id].orEmpty() + trackIds
        return AddToPlaylistResult.Added(trackIds.size)
    }
    override suspend fun moveEntry(id: PlaylistId, entryId: Long, toIndex: Int) = Unit
    override suspend fun removeEntry(id: PlaylistId, entryId: Long): PlaylistEntry? = null
    override suspend fun restoreEntry(id: PlaylistId, entry: PlaylistEntry) = Unit
    override suspend fun removedSongs(id: PlaylistId): Set<String> = emptySet()
    override suspend fun rememberRemoved(id: PlaylistId, uris: Set<String>) = Unit
}

/** Reproductor falso: guarda lo que se le pidió y permite fijar el estado. */
class FakePlaybackController : PlaybackController {
    val calls = mutableListOf<String>()
    val mutableState = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = mutableState
    override val progress: Flow<PlaybackProgress> = flowOf(PlaybackProgress())
    override val skipped = MutableSharedFlow<SkippedSong>(extraBufferCapacity = 4)

    fun setQueue(tracks: List<Track>, currentIndex: Int = 0) {
        mutableState.value = PlaybackState(
            queue = tracks.map { QueueItem("k${it.id.value}", it.id, it.title, it.artist, null, it.durationMs) },
            currentIndex = currentIndex,
        )
    }

    var lastFrom: String? = null

    override fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean, origin: PlayOrigin, from: String?) {
        lastFrom = from
        calls +=
            if (origin ==
                PlayOrigin.MANUAL
            ) {
                "play(${tracks.size},$startIndex,$shuffle)"
            } else {
                "play(${tracks.size},$startIndex,$shuffle,$origin)"
            }
    }
    override fun playNext(tracks: List<Track>) {
        calls += "playNext(${tracks.size})"
    }
    override fun addToQueue(tracks: List<Track>) {
        calls += "addToQueue(${tracks.size})"
    }
    override fun appendRecommended(tracks: List<Track>) {
        calls += "appendRecommended(${tracks.size})"
    }
    override fun togglePlayPause() {
        calls += "togglePlayPause"
    }
    override fun skipNext() {
        calls += "skipNext"
    }
    override fun skipPrevious() {
        calls += "skipPrevious"
    }
    override fun seekTo(positionMs: Long) {
        calls += "seekTo($positionMs)"
    }
    override fun toggleShuffle() {
        calls += "toggleShuffle"
    }
    override fun cycleRepeatMode() {
        calls += "cycleRepeatMode"
    }
    override fun playQueueItem(index: Int) {
        calls += "playQueueItem($index)"
    }
    override fun moveQueueItem(from: Int, to: Int) {
        calls += "moveQueueItem($from,$to)"
    }
    override fun removeQueueItem(index: Int) {
        calls += "removeQueueItem($index)"
    }
    override fun setSpeed(speed: Float) {
        calls += "setSpeed($speed)"
        mutableState.value = mutableState.value.copy(speed = speed)
    }
    override fun setSleepTimer(timer: SleepTimer?) {
        calls += "setSleepTimer($timer)"
        mutableState.value = mutableState.value.copy(sleepTimer = timer)
    }
}

/** Apunta los cambios de versión que se le piden; el de la canción puesta ([current]) espera a que se pase a otra. */
class FakePlayQueue : PlayQueue {
    val current = MutableStateFlow<TrackId?>(null)
    val replaced = MutableStateFlow<Map<TrackId, TrackId>>(emptyMap())

    /** Los órdenes que se le pidieron. */
    val arranged = mutableListOf<List<String>>()

    override suspend fun replace(old: TrackId, new: Track) {
        current.first { it != old }
        replaced.update { it + (old to new.id) }
    }

    override suspend fun arrange(keys: List<String>) {
        arranged += keys
    }
}

class FakeLibraryScanner : LibraryScanner {
    var scans = 0
    var scansAgain = 0
    override val state = MutableStateFlow<ScanState>(ScanState.Idle)
    override val availableFolders = MutableStateFlow<List<FolderSummary>>(emptyList())
    override val musicFolders = MutableStateFlow<List<dev.angel.sonora.core.domain.model.MusicFolder>>(emptyList())
    override val phoneAccess = MutableStateFlow(false)
    override val scanProgress = MutableStateFlow<dev.angel.sonora.core.domain.model.ScanProgress?>(null)
    val added = mutableListOf<String>()
    val removed = mutableListOf<String>()
    val replaced = mutableListOf<Pair<String, String>>()
    override suspend fun scan(again: Boolean) {
        scans++
        if (again) scansAgain++
    }
    override fun startWatching() = Unit
    override suspend fun addFolder(uri: String) {
        added += uri
    }
    override suspend fun removeFolder(uri: String) {
        removed += uri
    }
    override suspend fun replaceFolder(old: String, new: String) {
        replaced += old to new
    }
}

class FakeSettingsRepository : SettingsRepository {
    val current = MutableStateFlow(AppSettings())
    override val settings: Flow<AppSettings> = current
    override suspend fun setThemeMode(mode: ThemeMode) = current.update { it.copy(themeMode = mode) }
    override suspend fun setDynamicColor(enabled: Boolean) = current.update { it.copy(dynamicColor = enabled) }
    override suspend fun setCrossfadeSeconds(seconds: Int) = current.update { it.copy(crossfadeSeconds = seconds) }
    override suspend fun setAutomix(enabled: Boolean) = current.update { it.copy(automix = enabled) }
    override suspend fun setSkipSilence(enabled: Boolean) = current.update { it.copy(skipSilence = enabled) }
    override suspend fun setVisualizer(enabled: Boolean) = current.update { it.copy(visualizer = enabled) }
    override suspend fun setMusicFolders(uris: Set<String>) = current.update { it.copy(musicFolders = uris) }
    override suspend fun setPerformanceMode(mode: PerformanceMode) = current.update { it.copy(performanceMode = mode) }
    override suspend fun setReorderLocked(locked: Boolean) = current.update { it.copy(reorderLocked = locked) }
    override suspend fun setHiddenVideos(enabled: Boolean) = current.update { it.copy(hiddenVideos = enabled) }
    override suspend fun setSkipSponsors(enabled: Boolean) = current.update { it.copy(skipSponsors = enabled) }
    override suspend fun setVideoBackgroundAudio(enabled: Boolean) = current.update { it.copy(videoBackgroundAudio = enabled) }
    override suspend fun setAutoBackupFolder(folder: String?) = current.update { it.copy(autoBackupFolder = folder) }
    override suspend fun setRestoreOffered() = current.update { it.copy(restoreOffered = true) }
    override suspend fun setPhoneAccessAsked() = current.update { it.copy(phoneAccessAsked = true) }
    override suspend fun setDataFolderAsked() = current.update { it.copy(dataFolderAsked = true) }
    override suspend fun setDownloadsInSonoraFolder(enabled: Boolean) = current.update { it.copy(downloadsInSonoraFolder = enabled) }
    override suspend fun setHistoryInDataFolder(enabled: Boolean) = current.update { it.copy(historyInDataFolder = enabled) }
    override suspend fun setPastelPalette(id: String, customColor: Int?) =
        current.update { it.copy(pastelPalette = id, customColor = customColor ?: it.customColor) }
    override suspend fun setFolderExcluded(path: String, excluded: Boolean) = current.update {
        it.copy(excludedFolders = if (excluded) it.excludedFolders + path else it.excludedFolders - path)
    }
    override suspend fun setFoldersExcluded(paths: Set<String>, excluded: Boolean) = current.update {
        it.copy(excludedFolders = if (excluded) it.excludedFolders + paths else it.excludedFolders - paths)
    }
    override suspend fun setRefreshRate(hz: Int) = current.update { it.copy(refreshRateHz = hz) }
    override suspend fun updateStreaming(transform: (StreamingSettings) -> StreamingSettings) =
        current.update { it.copy(streaming = transform(it.streaming)) }
    override suspend fun updateAudio(transform: (AudioEffectsSettings) -> AudioEffectsSettings) =
        current.update { it.copy(audio = transform(it.audio)) }

    override suspend fun updateRecommendations(transform: (RecommendationSettings) -> RecommendationSettings) =
        current.update { it.copy(recommendations = transform(it.recommendations)) }
}

class FakePlaylistCoverStore(var importResult: String? = "file:///covers/1.jpg") : PlaylistCoverStore {
    val deleted = mutableListOf<PlaylistId>()

    /** Mientras no se complete, leer la imagen espera. */
    var slow: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override suspend fun import(playlistId: PlaylistId, sourceUri: String): String? {
        slow?.await()
        return importResult
    }
    override suspend fun delete(playlistId: PlaylistId) {
        deleted += playlistId
    }
}

/** Catálogo en línea en memoria: [results] por fuente y registro de búsquedas. */
class FakeOnlineCatalog : OnlineCatalog {
    val sources = MutableStateFlow(setOf(TrackSource.AUDIUS))
    var suggested = emptyList<String>()
    val results = mutableMapOf<TrackSource, List<RemoteTrack>>()
    val searches = mutableListOf<String>()
    var failing = emptySet<TrackSource>()
    private val saved = mutableMapOf<String, Track>()

    override val availableSources: Flow<Set<TrackSource>> = sources

    override suspend fun suggestions(query: String): List<String> = suggested

    override suspend fun search(query: String): OnlineSearchResults {
        searches += query
        val active = sources.value
        return OnlineSearchResults(
            query = query,
            bySource = active.filter { it !in failing }.associateWith { source ->
                results[source].orEmpty().filter { it.title.contains(query, ignoreCase = true) }
            },
            failed = active.intersect(failing),
        )
    }

    override suspend fun trending(source: TrackSource, genre: ExploreGenre?): List<RemoteTrack> {
        if (source in failing) throw java.io.IOException("sin red")
        return results[source].orEmpty()
    }

    override suspend fun save(tracks: List<RemoteTrack>): List<Track> = tracks.map { remote ->
        saved.getOrPut(remote.uri) {
            testTrack(id = (saved.size + REMOTE_ID_BASE).toLong(), title = remote.title, artist = remote.artist)
                // El género del catálogo (o ninguno), no el "Rock" de testTrack: así se guarda en la app.
                .copy(source = remote.source, uri = remote.uri, genre = remote.genre)
        }
    }

    private companion object {
        const val REMOTE_ID_BASE = 10_000
    }
}

class FakeRemoteTrackRepository : RemoteTrackRepository {
    val tracks = mutableMapOf<String, Track>()

    /** Las portadas puestas a las que no tenían. */
    val artwork = mutableMapOf<TrackId, String>()

    override suspend fun setMissingArtwork(id: TrackId, url: String) {
        artwork.getOrPut(id) { url }
    }

    override suspend fun upsert(tracks: List<RemoteTrack>): List<Track> = tracks.map { remote ->
        this.tracks.getOrPut(remote.uri) {
            testTrack(id = (this.tracks.size + 1).toLong(), title = remote.title, artist = remote.artist)
                .copy(source = remote.source, uri = remote.uri, durationMs = remote.durationMs)
        }
    }

    override suspend fun get(source: TrackSource, sourceId: String): Track? = tracks[RemoteTrack.remoteUri(source, sourceId)]

    override suspend fun pruneOrphans(epochSec: Long, keep: Set<Long>): Int = 0
}

class FakeDownloadStore : DownloadStore {
    val files = mutableMapOf<TrackId, DownloadedFile>()
    val states = MutableStateFlow<Map<TrackId, DownloadState>>(emptyMap())

    /** Lo que devuelve [observeAll]; las pruebas lo cambian para simular descargas. */
    val all = MutableStateFlow<List<Download>>(emptyList())

    override fun observeAll(): Flow<List<Download>> = all
    override fun observe(id: TrackId): Flow<Download?> = flowOf(null)
    override suspend fun get(id: TrackId): Download? = null
    override suspend fun file(id: TrackId): DownloadedFile? = files[id]
    override suspend fun markQueued(ids: List<TrackId>) = states.update { it + ids.associateWith { DownloadState.QUEUED } }
    override suspend fun markRunning(id: TrackId, provider: ProviderId, totalBytes: Long?) = states.update {
        it +
            (id to DownloadState.RUNNING)
    }
    override suspend fun updateProgress(id: TrackId, downloadedBytes: Long) = Unit
    override suspend fun markDone(id: TrackId, file: DownloadedFile) {
        files[id] = file
        states.update { it + (id to DownloadState.DONE) }
    }
    override suspend fun markFailed(id: TrackId, error: String?) = states.update { it + (id to DownloadState.FAILED) }
    override suspend fun delete(id: TrackId) {
        files -= id
        states.update { it - id }
    }
}

/** "Mejorar calidad" que solo apunta lo que se le pide; las pruebas cambian lo que se ve. */
class FakeQualityImprover : QualityImprover {
    override val review = MutableStateFlow(QualityReview(emptyMap(), total = 0, reviewed = 0, ReviewStatus.STOPPED))
    override val songs = MutableStateFlow<List<ImprovableSong>>(emptyList())
    override val leftovers = MutableStateFlow<List<Track>>(emptyList())

    /** Cada vez que se pidió buscar; true si fue otra vez desde el principio. */
    val analyses = mutableListOf<Boolean>()
    var pauses = 0
    val improved = mutableMapOf<TrackId, QualityOption>()

    override suspend fun analyze(again: Boolean) {
        analyses += again
    }

    override suspend fun pause() {
        pauses++
    }

    /** Cada vez que se pidió seguir, y si era también con las canciones nuevas. */
    val resumes = mutableListOf<Boolean>()

    override suspend fun resume(newSongs: Boolean) {
        resumes += newSongs
    }

    override fun improve(choices: Map<TrackId, QualityOption>) {
        improved += choices
    }

    override fun start() = Unit
}

/** Una cola que solo apunta lo que se le pide; [formatRequests] lo cambian las pruebas. */
class FakeDownloader : Downloader {
    override val formatRequests = MutableStateFlow<List<FormatRequest>>(emptyList())

    /** Cada canción pedida, con el formato elegido (o null). */
    val enqueued = mutableListOf<Pair<Track, StreamCandidate?>>()
    val removed = MutableStateFlow<List<TrackId>>(emptyList())

    override suspend fun enqueue(tracks: List<Track>, preferred: StreamCandidate?) {
        enqueued += tracks.map { it to preferred }
    }

    override suspend fun remove(track: Track) {
        enqueued.removeAll { it.first == track }
        removed.update { it + track.id }
    }
}

class FakeProviderHealthStore : ProviderHealthStore {
    val events = MutableStateFlow<List<ProviderEvent>>(emptyList())

    override suspend fun record(event: ProviderEvent) = events.update { it + event }
    override suspend fun since(epochMs: Long): List<ProviderEvent> = events.value.filter { it.atMs >= epochMs }
    override fun observeSince(epochMs: Long): Flow<List<ProviderEvent>> = events.map { list -> list.filter { it.atMs >= epochMs } }
    override suspend fun deleteBefore(epochMs: Long) = events.update { list -> list.filter { it.atMs >= epochMs } }
}

/** "Buscar carátulas" que solo cuenta cuántas veces se pidió. */
class FakeArtworkFixer : ArtworkFixer {
    override val state = MutableStateFlow<ArtworkFixState>(ArtworkFixState.Idle)
    var starts = 0

    /** Lo que contesta al elegir una a mano. */
    var chosen = ArtworkLookup.FOUND

    override fun start() {
        starts++
    }

    override suspend fun runAll(since: Long, onProgress: suspend (done: Int, total: Int) -> Unit): Boolean = true

    override suspend fun findFor(track: Track): ArtworkLookup = ArtworkLookup.NOT_FOUND

    override suspend fun choose(track: Track, match: dev.angel.sonora.core.domain.repository.SongMatch): ArtworkLookup = chosen
}

/** Red controlable desde la prueba. */
class FakeNetworkStatus(online: Boolean = true, metered: Boolean = false) : NetworkStatus {
    override val canStream = MutableStateFlow(online)
    override val downloadedOnly = MutableStateFlow(false)
    override val isMetered = MutableStateFlow(metered)

    /** La red de ahora; otro valor es pasar a otra red (de datos a Wi-Fi). */
    val network = MutableStateFlow(1L)
    override val networkChanges = network
}

/** Resolvedor en memoria: [served] simula lo último entregado por canción. */
class FakeStreamResolver : StreamResolver {
    val served = mutableMapOf<Pair<TrackSource, String>, ResolvedStream>()

    override suspend fun resolve(source: TrackSource, sourceId: String): ResolvedStream =
        served[source to sourceId] ?: throw java.io.IOException("sin stream")

    override fun reportPlaybackFailure(source: TrackSource, sourceId: String, error: String?) = Unit

    /** Cada llamada a [prefetch], en orden. */
    val prefetched = mutableListOf<List<Pair<TrackSource, String>>>()

    /** Lo que hace [prefetch] después de anotar lo pedido (p. ej. quedarse esperando para probar que se cancela). */
    var onPrefetch: suspend () -> Unit = {}

    override suspend fun prefetch(items: List<Pair<TrackSource, String>>) {
        prefetched.add(items)
        onPrefetch()
    }

    override fun lastServed(source: TrackSource, sourceId: String): ResolvedStream? = served[source to sourceId]
}

class FakeAudioRouteMonitor(initial: AudioRoute = AudioRoute(output = AudioOutput.SPEAKER)) : AudioRouteMonitor {
    override val route = MutableStateFlow(initial)
    override val knownHeadphones = MutableStateFlow<List<dev.angel.sonora.core.domain.model.Headphones>>(emptyList())
    var refreshes = 0

    /** "vincular", "desvincular" y "pedir códec", en el orden en que se pidieron. */
    val calls = mutableListOf<String>()

    override fun refresh() {
        refreshes++
    }

    override suspend fun linkHeadphones(): IntentSender? {
        calls += "vincular"
        return null
    }

    override fun unlinkHeadphones() {
        calls += "desvincular"
    }

    override fun askBestCodec() {
        calls += "pedir códec"
    }
}

class FakePlaybackInsights(initial: SentAudio? = null) : PlaybackInsights {
    var audio = AudioInsights()
    override val sent = MutableStateFlow(initial)
    override fun audio() = audio
}

class FakeLyricsRepository(var lyrics: Lyrics? = null) : LyricsRepository {
    val requested = mutableListOf<TrackId>()

    override suspend fun get(track: Track): Lyrics? {
        requested += track.id
        return lyrics
    }
}

class FakeSearchHistory : SearchHistoryRepository {
    val current = MutableStateFlow(emptyList<String>())
    override val recentSearches: Flow<List<String>> = current
    override suspend fun addSearch(query: String) = current.update { listOf(query.trim()) + (it - query.trim()) }
    override suspend fun removeSearch(query: String) = current.update { it - query }
    override suspend fun clearSearches() = current.update { emptyList() }
}

class FakePlaylistTransfer : PlaylistTransfer {
    val exported = mutableListOf<Pair<PlaylistId, PlaylistFormat>>()
    override suspend fun export(id: PlaylistId, format: PlaylistFormat, destination: String): Int {
        exported += id to format
        return 0
    }
}

class FakeAudioSpectrum(override var permissionGranted: Boolean = false) : AudioSpectrum {
    val levels = MutableStateFlow(FloatArray(0))
    override fun bands(count: Int): Flow<FloatArray> = levels
}

/** "Importar desde un enlace" que no hace nada (las pantallas que solo lo muestran). */
class FakePlaylistLinkImporter : dev.angel.sonora.core.domain.repository.PlaylistLinkImporter {
    override val state = MutableStateFlow<dev.angel.sonora.core.domain.repository.LinkImportState>(
        dev.angel.sonora.core.domain.repository.LinkImportState.Idle,
    )
    var refreshes = 0
    val started = mutableListOf<String>()
    override fun findLink(text: String): String? = null
    override fun start(link: String) {
        started += link
    }
    override fun reset() = Unit
    override suspend fun refresh(id: PlaylistId): Int = 0.also { refreshes++ }
    override suspend fun refreshAll(): Int = 0
}

/** Aviso de versión nueva controlable desde la prueba. */
class FakeUpdateNotice : dev.angel.sonora.core.domain.repository.UpdateNotice {
    override val available = MutableStateFlow<dev.angel.sonora.core.domain.repository.AppUpdate?>(null)
    override val progress = MutableStateFlow<dev.angel.sonora.core.domain.repository.UpdateProgress>(
        dev.angel.sonora.core.domain.repository.UpdateProgress.Idle,
    )
    var installs = 0
    override fun check() = Unit
    override fun install() {
        installs++
    }
}

class FakeUserDataFolder(
    override var hasAccess: Boolean = false,
    var stored: dev.angel.sonora.core.domain.repository.SavedUserData? = null,
) : dev.angel.sonora.core.domain.repository.UserDataFolder {
    var saves = 0
    var restored = 0
    var setAside = 0
    var downloads: java.io.File? = null
    var clearedPrevious = 0

    /** true: el próximo guardado falla (sin espacio o sin permiso). */
    var failSaves = false

    /** Mientras no se complete, guardar y recuperar esperan (un teléfono lento). */
    var slow: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override var restoring = false

    /** La base se dañó y la app empezó vacía. */
    var lost = false

    override suspend fun libraryLost() = lost

    override fun forgetLoss() {
        lost = false
    }

    override suspend fun saved() = stored.takeIf { hasAccess }
    override suspend fun save() {
        slow?.await()
        if (failSaves) throw java.io.IOException("sin espacio")
        saves++
    }
    override fun startAutoSave() = Unit
    override fun saveSoon() {
        saves++
    }
    override suspend fun restore(): dev.angel.sonora.core.domain.repository.BackupSummary {
        slow?.await()
        restored++
        return dev.angel.sonora.core.domain.repository.BackupSummary(likes = stored?.likes ?: 0, playlists = stored?.playlists ?: 0)
    }
    override var folderName: String = "Surco"

    override suspend fun clearPrevious() {
        clearedPrevious++
    }

    override suspend fun setAside() {
        setAside++
        stored = null
    }
    override suspend fun downloadsDirectory() = downloads
    override fun isInDownloads(file: java.io.File) = downloads != null && file.parentFile == downloads
}

class FakeLyricsOffsets : LyricsOffsets {
    val saved = MutableStateFlow<Map<TrackId, Long>>(emptyMap())

    override fun observe(id: TrackId): Flow<Long> = saved.map { it[id] ?: 0L }
    override suspend fun set(id: TrackId, offsetMs: Long) = saved.update { it + (id to offsetMs) }
}

/** Guarda en memoria lo que se anota, en el orden en que pasó. */
class FakeProblemLog : dev.angel.sonora.core.domain.repository.ProblemLog {
    val recorded = mutableListOf<ProblemEntry>()

    override fun record(what: ErrorCode, error: Throwable?, detail: String?) {
        recorded += ProblemEntry(atMs = 0L, what, ErrorReason.of(error), listOfNotNull(detail, error?.toString()).joinToString(" · "))
    }

    override suspend fun recent() = recorded.reversed()

    override suspend fun counts() = recorded.groupBy { it.code }.values.map { same ->
        ProblemCount(same.first().what, same.first().reason, same.size, firstMs = 0L, lastMs = 0L, version = "prueba")
    }
}

class FakeAppNotes(val lines: MutableList<String> = mutableListOf()) : AppNotes {
    override fun session(line: String) {
        lines += line
    }

    override suspend fun sessions() = lines.toList()
}

class FakeSelfCheck(var result: List<String> = emptyList()) : SelfCheck {
    var runs = 0

    override suspend fun runIfDue() {
        runs++
    }

    override suspend fun last() = result
}

/** Guarda en memoria lo que se anota: [resolutions] y [plays] en el orden en que pasó. */
class FakeStartupLog : dev.angel.sonora.core.domain.streaming.StartupLog {
    /** La canción (fuente e id) y cómo se resolvió. */
    val resolutions = mutableListOf<Pair<Pair<TrackSource, String>, dev.angel.sonora.core.domain.streaming.StartupResolution>>()
    val plays = mutableListOf<Triple<TrackSource, String, Long>>()
    var entries = emptyList<dev.angel.sonora.core.domain.streaming.StartupEntry>()

    override fun resolved(source: TrackSource, sourceId: String, resolution: dev.angel.sonora.core.domain.streaming.StartupResolution) {
        resolutions += (source to sourceId) to resolution
    }

    override fun playing(source: TrackSource, sourceId: String, soundMs: Long) {
        plays += Triple(source, sourceId, soundMs)
    }

    override suspend fun recent() = entries
}

/** Precarga que solo anota lo pedido, en orden; [onPreload] permite simular una que tarda (para probar que se cancela). */
class FakeAudioPreloader : dev.angel.sonora.core.domain.streaming.AudioPreloader {
    val preloaded = mutableListOf<List<Pair<TrackSource, String>>>()
    var onPreload: suspend () -> Unit = {}

    override suspend fun preload(items: List<Pair<TrackSource, String>>) {
        preloaded += items
        onPreload()
    }
}

class FakeOnlineBrowser : dev.angel.sonora.core.domain.streaming.OnlineBrowser {
    var albums = emptyList<dev.angel.sonora.core.domain.streaming.OnlineAlbum>()
    var artists = emptyList<dev.angel.sonora.core.domain.streaming.OnlineArtist>()
    var albumTracks = emptyList<RemoteTrack>()
    var fails = false

    /** Lo que se buscó (cada texto, una vez por los álbumes y otra por los artistas). */
    val searches = mutableListOf<String>()

    override suspend fun albums(query: String) = search(query) { albums }
    override suspend fun artists(query: String) = search(query) { artists }

    private fun <T> search(query: String, found: () -> List<T>): List<T> {
        searches += query
        if (fails) throw java.io.IOException("sin red")
        return found()
    }

    override suspend fun album(url: String): dev.angel.sonora.core.domain.streaming.OnlineAlbumDetail {
        if (fails) throw java.io.IOException("sin red")
        val album = albums.firstOrNull { it.url == url } ?: dev.angel.sonora.core.domain.streaming.OnlineAlbum(url, "Álbum", "Artista")
        return dev.angel.sonora.core.domain.streaming.OnlineAlbumDetail(album, albumTracks)
    }
}

/** Transmitir (DLNA) sin red: registra lo que se pidió. */
class FakeCastController : dev.angel.sonora.core.domain.playback.CastController {
    override val status = kotlinx.coroutines.flow.MutableStateFlow(dev.angel.sonora.core.domain.playback.CastStatus())
    var searches = 0

    override fun search() {
        searches++
    }

    override fun connect(device: dev.angel.sonora.core.domain.playback.CastDevice) {
        status.value = status.value.copy(connected = device)
    }

    override fun disconnect() {
        status.value = status.value.copy(connected = null)
    }
}

/** Registro de diagnóstico en memoria: guarda los eventos para revisarlos en las pruebas. */
class FakeDiagnostics(on: Boolean = true) : dev.angel.sonora.core.domain.repository.Diagnostics {
    private val state = MutableStateFlow(on)
    val events = mutableListOf<Pair<String, String>>()

    override val enabled: kotlinx.coroutines.flow.StateFlow<Boolean> = state

    override fun setEnabled(enabled: Boolean) {
        state.value = enabled
    }

    override fun event(area: String, message: String) {
        if (state.value) events += area to message
    }

    override suspend fun text(): String? = events.takeIf { it.isNotEmpty() }?.joinToString("\n") { "[${it.first}] ${it.second}" }

    override suspend fun clear() = events.clear()
}
