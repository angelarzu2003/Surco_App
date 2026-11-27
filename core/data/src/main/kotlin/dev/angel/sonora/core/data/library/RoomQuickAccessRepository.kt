package dev.angel.sonora.core.data.library

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.QuickAccessDao
import dev.angel.sonora.core.database.entity.PlayContextRow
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
import kotlinx.coroutines.flow.map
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
            val (allPins, lists, liked) = inputs
            // Lo quitado a mano se guarda en la misma tabla con el prefijo HIDDEN (sin migrar la base).
            val (hiddenRows, pins) = allPins.partition { it.key.startsWith(HIDDEN) }
            val now = System.currentTimeMillis()
            val plays = dao.recentPlays(since = now - WINDOW_MS, limit = MAX_PLAYS).map {
                PlayContext(TrackId(it.trackId), it.startedAt, it.albumId, it.album, it.artist, it.artworkUri, weightOf(it))
            } + likedAsPlays(liked, now)
            val inLists = dao.playlistTracks().groupBy({ PlaylistId(it.playlistId) }, { TrackId(it.trackId) })
                .mapValues { (_, ids) -> ids.toHashSet() }
            QuickAccessRanking.rank(
                QuickAccessSources(
                    plays = plays,
                    playlists = lists,
                    playlistTracks = inLists,
                    liked = liked.mapTo(HashSet()) { it.id },
                    pins = pins.map { it.key },
                    hidden = hiddenRows.mapTo(HashSet()) { it.key.removePrefix(HIDDEN) },
                    nowMs = now,
                    round = inputs.round,
                ),
            )
        }
            // Solo artistas de tu gusto (pedido del dueño, 26/11): ni tus listas, ni álbumes, ni Me gusta, ni mixes. Al
            // tocar uno se abre su página (sus canciones con alguna de un artista parecido), nunca suena directo.
            .map { items -> items.filter { it.target is QuickAccessTarget.ArtistTarget } }
            .flowOn(io)

    override suspend fun hide(target: QuickAccessTarget) = withContext(io) {
        dao.unpin(target.key)
        dao.pin(QuickAccessPinEntity(HIDDEN + target.key, System.currentTimeMillis()))
    }

    override suspend fun setPinned(target: QuickAccessTarget, pinned: Boolean) = withContext(io) {
        if (pinned) dao.pin(QuickAccessPinEntity(target.key, System.currentTimeMillis())) else dao.unpin(target.key)
    }

    private data class Inputs(val pins: List<QuickAccessPinEntity>, val lists: List<Playlist>, val liked: List<Track>, val round: Int)

    /**
     * Cuánto dice de tu gusto una escucha: saltada antes de la mitad no cuenta, y lo que puso solo un mix o el
     * autoplay cuenta poco (así no sale en Acceso rápido algo que sonó sin elegirlo, como un noticiero de la radio).
     */
    private fun weightOf(row: PlayContextRow): Double = when {
        row.endReason == SKIPPED && row.fraction < HALF -> 0.0
        row.origin == RECOMMENDED -> AUTOPLAY_WEIGHT
        else -> 1.0
    }

    /**
     * Tus "Me gusta" también dicen qué artistas te gustan: cada uno cuenta como media escucha de hace una semana (pesa
     * menos que lo que escuchas seguido, pero alcanza para que un artista que te gusta salga aunque lo escuches poco).
     */
    private fun likedAsPlays(liked: List<Track>, now: Long): List<PlayContext> = liked.map {
        PlayContext(it.id, now - QuickAccessRanking.HALF_LIFE_MS, null, "", it.artist, it.artworkUri, LIKED_WEIGHT)
    }

    private companion object {
        const val LIKED_WEIGHT = 0.5
        const val HIDDEN = "hidden:"
        const val SKIPPED = "SKIPPED"
        const val RECOMMENDED = "RECOMMENDATION"
        const val HALF = 0.5f
        const val AUTOPLAY_WEIGHT = 0.25

        /** Más de 8 semanas atrás pesa menos de 1/256: no cambia el orden. */
        const val WINDOW_MS = 8L * QuickAccessRanking.HALF_LIFE_MS
        const val MAX_PLAYS = 3_000
    }
}
