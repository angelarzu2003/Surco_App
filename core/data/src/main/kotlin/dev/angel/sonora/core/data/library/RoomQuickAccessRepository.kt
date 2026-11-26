package dev.angel.sonora.core.data.library

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.QuickAccessDao
import dev.angel.sonora.core.database.entity.QuickAccessPinEntity
import dev.angel.sonora.core.domain.model.PlayContext
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.QuickAccessItem
import dev.angel.sonora.core.domain.model.QuickAccessRanking
import dev.angel.sonora.core.domain.model.QuickAccessSources
import dev.angel.sonora.core.domain.model.QuickAccessTarget
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.QuickAccessRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext

/** Se recalcula al fijar, al cambiar las listas o los Me gusta; las escuchas se leen en ese momento. */
@Singleton
class RoomQuickAccessRepository @Inject constructor(
    private val dao: QuickAccessDao,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) : QuickAccessRepository {

    /** Cuántas veces se deslizó para actualizar (0 = el orden de siempre). */
    private val round = MutableStateFlow(0)

    override fun reshuffle() {
        round.value++
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observe(): Flow<List<QuickAccessItem>> =
        combine(dao.observePins(), playlists.observePlaylists(), library.observeTracks(TrackFilter.Liked), round) { pins, lists, liked, r ->
            Inputs(pins, lists, liked, r)
        }.mapLatest { inputs ->
            val (pins, lists, liked) = inputs
            val now = System.currentTimeMillis()
            val plays = dao.recentPlays(since = now - WINDOW_MS, limit = MAX_PLAYS).map {
                PlayContext(TrackId(it.trackId), it.startedAt, it.albumId, it.album, it.artist, it.artworkUri)
            }
            val inLists = dao.playlistTracks().groupBy({ PlaylistId(it.playlistId) }, { TrackId(it.trackId) })
                .mapValues { (_, ids) -> ids.toHashSet() }
            QuickAccessRanking.rank(
                QuickAccessSources(
                    plays = plays,
                    playlists = lists,
                    playlistTracks = inLists,
                    liked = liked.mapTo(HashSet()) { it.id },
                    pins = pins.map { it.key },
                    nowMs = now,
                    round = inputs.round,
                ),
            )
        }.flowOn(io)

    override suspend fun setPinned(target: QuickAccessTarget, pinned: Boolean) = withContext(io) {
        if (pinned) dao.pin(QuickAccessPinEntity(target.key, System.currentTimeMillis())) else dao.unpin(target.key)
    }

    private data class Inputs(val pins: List<QuickAccessPinEntity>, val lists: List<Playlist>, val liked: List<Track>, val round: Int)

    private companion object {
        /** Más de 8 semanas atrás pesa menos de 1/256: no cambia el orden. */
        const val WINDOW_MS = 8L * QuickAccessRanking.HALF_LIFE_MS
        const val MAX_PLAYS = 3_000
    }
}
