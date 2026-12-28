package dev.angel.sonora.core.data.library

import android.os.SystemClock
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.sqlite.db.SupportSQLiteQuery
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.data.mapper.toDomain
import dev.angel.sonora.core.data.mapper.toFolder
import dev.angel.sonora.core.data.mapper.toGenre
import dev.angel.sonora.core.data.search.FtsQuery
import dev.angel.sonora.core.database.TrackQueries
import dev.angel.sonora.core.database.dao.PlaylistDao
import dev.angel.sonora.core.database.dao.SignalDao
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.database.entity.FeedbackEntity
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.model.AlbumSummary
import dev.angel.sonora.core.domain.model.ArtistSummary
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.GenreSummary
import dev.angel.sonora.core.domain.model.PlaylistHit
import dev.angel.sonora.core.domain.model.SearchRelevance
import dev.angel.sonora.core.domain.model.SearchResults
import dev.angel.sonora.core.domain.model.SpellFix
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSort
import dev.angel.sonora.core.domain.repository.LibraryRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class RoomLibraryRepository @Inject constructor(
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val signalDao: SignalDao,
    private val config: LibraryConfig,
    @IoDispatcher private val io: CoroutineDispatcher,
) : LibraryRepository {

    override fun observeTracks(filter: TrackFilter, sort: TrackSort): Flow<List<Track>> =
        trackDao.observeRows(tracksQuery(filter, sort)).map { it.toDomain() }

    override fun pageTracks(filter: TrackFilter, sort: TrackSort): Flow<PagingData<Track>> =
        Pager(PagingConfig(pageSize = PAGE_SIZE, enablePlaceholders = true)) { trackDao.pageRows(tracksQuery(filter, sort)) }
            .flow
            .map { page -> page.map { it.toDomain() } }

    private fun tracksQuery(filter: TrackFilter, sort: TrackSort): SupportSQLiteQuery {
        val order = when {
            filter is TrackFilter.Album -> TrackQueries.Order.ALBUM_TRACK
            filter is TrackFilter.Liked -> TrackQueries.Order.LIKED
            sort == TrackSort.RECENTLY_ADDED -> TrackQueries.Order.RECENTLY_ADDED
            sort == TrackSort.MOST_PLAYED -> TrackQueries.Order.MOST_PLAYED
            else -> TrackQueries.Order.TITLE
        }
        val query = when (filter) {
            TrackFilter.All -> TrackQueries.tracks(TrackQueries.Filter.ALL, null, order)
            TrackFilter.Liked -> TrackQueries.tracks(TrackQueries.Filter.LIKED, null, order)
            TrackFilter.HiRes -> TrackQueries.tracks(TrackQueries.Filter.HI_RES, null, order)
            is TrackFilter.Album -> TrackQueries.tracks(TrackQueries.Filter.ALBUM, filter.albumId, order)
            is TrackFilter.Artist -> TrackQueries.tracks(TrackQueries.Filter.ARTIST, filter.name, order)
            is TrackFilter.Genre -> TrackQueries.tracks(TrackQueries.Filter.GENRE, filter.name, order)
            is TrackFilter.Folder -> TrackQueries.tracks(TrackQueries.Filter.FOLDER, filter.path, order)
        }
        return query
    }

    override fun observeTrack(id: TrackId): Flow<Track?> = trackDao.observeTrack(id.value).map { it?.toDomain() }

    override fun observeAlbums(): Flow<List<AlbumSummary>> = trackDao.observeAlbums().map { rows -> rows.map { it.toDomain() } }

    override fun observeAlbum(albumId: Long): Flow<AlbumSummary?> = trackDao.observeAlbum(albumId).map { it?.toDomain() }

    override fun observeArtists(): Flow<List<ArtistSummary>> = trackDao.observeArtists().map { rows -> rows.map { it.toDomain() } }

    override fun observeGenres(): Flow<List<GenreSummary>> = trackDao.observeGenres().map { rows -> rows.map { it.toGenre() } }

    override fun observeFolders(): Flow<List<FolderSummary>> = trackDao.observeFolders().map { rows -> rows.map { it.toFolder() } }

    override fun observeRecentlyAdded(limit: Int): Flow<List<Track>> = trackDao.observeRecentlyAdded(limit).map { it.toDomain() }

    override fun observeRecentlyPlayed(limit: Int): Flow<List<Track>> = trackDao.observeRecentlyPlayed(limit).map { it.toDomain() }

    override fun observeMostPlayed(limit: Int): Flow<List<Track>> =
        trackDao.observeMostPlayed(limit, TrackQueries.MOST_PLAYED_MIN_FRACTION).map { it.toDomain() }

    override fun observeTrackCount(): Flow<Int> = trackDao.observeCount()

    override suspend fun getTracks(ids: List<TrackId>): List<Track> = withContext(io) {
        val byId = ids.map { it.value }
            .distinct()
            .chunked(SQL_CHUNK)
            .flatMap { trackDao.getTracks(it) }
            .associateBy { it.track.id }
        // Respeta el orden pedido.
        ids.mapNotNull { byId[it.value]?.toDomain() }
    }

    override suspend fun search(query: String): SearchResults = withContext(io) {
        val match = FtsQuery.build(query) ?: return@withContext SearchResults.empty(query)
        val tokens = FtsQuery.tokens(query)
        // El orden del índice no distingue "es de Lady Gaga" de "menciona a Lady Gaga": se reordena por relevancia, y solo después
        // se recorta. Al revés, con más de 50 coincidencias quedaban las primeras del abecedario y "You" no salía al buscar "you".
        val matches = trackDao.search(match, config.searchCandidateLimit).toDomain()
        val all = SearchRelevance.rank(matches, query, Track::title, Track::artist)
        val tracks = all.take(config.searchResultLimit)

        val albums = all
            .filter { it.albumId != null && FtsQuery.matchesAllPrefixes(it.album, tokens) }
            .distinctBy { it.albumId }
            .map { AlbumSummary(it.albumId!!, it.album, it.artist, 0, it.year, it.artworkUri) }
        val artists = all
            .filter { it.artist.isNotEmpty() && FtsQuery.matchesAllPrefixes(it.artist, tokens) }
            .distinctBy { it.artist }
            .map { ArtistSummary(it.artist, 0, 0, it.artworkUri) }
            .sortedByDescending { SearchRelevance.score(query, "", it.name) }
        val playlists = playlistDao.searchByName(FtsQuery.likePattern(query))
            .map { it.toDomain(previewArtwork = emptyList()) }

        SearchResults(query, tracks, albums, artists, playlists, playlistHits(tracks))
    }

    /** Las palabras de la biblioteca y cuándo se leyeron: escribiendo se pregunta varias veces seguidas. */
    @Volatile private var vocabulary: Pair<Long, Map<String, Int>>? = null

    override suspend fun searchSimilar(query: String, strict: Boolean): SearchResults = withContext(io) {
        val fixed = SpellFix.fromWords(query, words(), strict) ?: return@withContext SearchResults.empty(query)
        search(fixed).copy(query = query, similarTo = fixed)
    }

    private suspend fun words(): Map<String, Int> {
        val now = SystemClock.elapsedRealtime()
        vocabulary?.let { (at, words) -> if (now - at < VOCABULARY_MS) return words }
        val counts = HashMap<String, Int>()
        trackDao.names().forEach { names ->
            SpellFix.words("${names.title} ${names.artist} ${names.album}").toSet().forEach { counts.merge(it, 1, Int::plus) }
        }
        vocabulary = now to counts
        return counts
    }

    /** Las listas con alguna canción encontrada, en el orden de Listas, y debajo esas canciones en orden de relevancia. */
    private suspend fun playlistHits(tracks: List<Track>): List<PlaylistHit> {
        if (tracks.isEmpty()) return emptyList()
        val refs = playlistDao.playlistsContaining(tracks.map { it.id.value })
        if (refs.isEmpty()) return emptyList()
        val inList = refs.groupBy({ it.playlistId }, { it.trackId }).mapValues { (_, ids) -> ids.toHashSet() }
        return playlistDao.observePlaylists().first()
            .filter { it.playlist.id in inList }
            .map { row ->
                val ids = inList.getValue(row.playlist.id)
                PlaylistHit(row.toDomain(previewArtwork = emptyList()), tracks.filter { it.id.value in ids })
            }
    }

    override suspend fun playedAmong(ids: List<TrackId>): Set<TrackId> = withContext(io) {
        if (ids.isEmpty()) emptySet() else signalDao.playedAmong(ids.map { it.value }).mapTo(HashSet()) { TrackId(it) }
    }

    override suspend fun moveLiked(id: TrackId, toIndex: Int) = withContext(io) {
        val order = signalDao.likedOrder().toMutableList()
        val from = order.indexOf(id.value)
        if (from < 0) return@withContext
        order.add(toIndex.coerceIn(0, order.lastIndex), order.removeAt(from))
        signalDao.saveLikedOrder(order)
    }

    override suspend fun setLiked(id: TrackId, liked: Boolean) = setFeedback(id, if (liked) Feedback.LIKE else null)

    override suspend fun likeAll(ids: List<TrackId>) = withContext(io) {
        val now = System.currentTimeMillis()
        // Se ordenan por fecha, la más nueva arriba: con un milisegundo entre una y otra quedan en el orden que traían.
        signalDao.upsertAllFeedback(ids.mapIndexed { index, id -> FeedbackEntity(id.value, FeedbackEntity.LIKE, now - index) })
    }

    override fun observeFeedback(id: TrackId): Flow<Feedback?> =
        signalDao.observeFeedback(id.value).map { type -> Feedback.entries.firstOrNull { it.name == type } }

    override suspend fun setFeedback(id: TrackId, feedback: Feedback?) = withContext(io) {
        if (feedback == null) {
            signalDao.deleteFeedback(id.value)
        } else {
            signalDao.upsertFeedback(FeedbackEntity(id.value, feedback.name, System.currentTimeMillis()))
        }
    }

    private companion object {
        /** Unas tres pantallas de canciones por página. */
        const val PAGE_SIZE = 60

        /** SQLite limita los parámetros por consulta; se piden en bloques. */
        const val SQL_CHUNK = 500
        const val VOCABULARY_MS = 30_000L
    }
}
