package dev.angel.sonora.core.data.history

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.data.mapper.toDomain
import dev.angel.sonora.core.database.dao.RecapDao
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.domain.model.Recap
import dev.angel.sonora.core.domain.model.RecapCalculator
import dev.angel.sonora.core.domain.model.RecapCount
import dev.angel.sonora.core.domain.model.RecapEvent
import dev.angel.sonora.core.domain.model.RecapPeriod
import dev.angel.sonora.core.domain.model.RecapTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.RecapRepository
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class RoomRecapRepository @Inject constructor(
    private val recapDao: RecapDao,
    private val trackDao: TrackDao,
    @IoDispatcher private val io: CoroutineDispatcher,
) : RecapRepository {

    /** Zona del teléfono al momento de consultar (un viaje cambia en qué mes cae una escucha nocturna). */
    internal var zone: () -> ZoneId = { ZoneId.systemDefault() }

    override suspend fun periods(): List<RecapPeriod> = withContext(io) {
        val zone = zone()
        val months = recapDao.playedHours().map { RecapPeriod.of(it * MS_PER_HOUR, zone) }.toSortedSet(NEWEST_FIRST)
        months.groupBy { it.year }.flatMap { (year, list) -> list + RecapPeriod(year) }
    }

    override suspend fun recap(period: RecapPeriod): Recap = withContext(io) {
        val zone = zone()
        val range = period.range(zone)
        val end = range.last + 1
        val events = recapDao.events(range.first, end).map {
            RecapEvent(
                it.trackId,
                it.startedAt,
                it.listenedMs,
                it.fraction,
                it.artist,
                it.genre,
                it.bpm,
                durationMs = it.durationMs,
                // Del historial de YouTube Music: se sabe que sonó, no cuánto (los minutos no las cuentan).
                imported = it.origin == RoomPlaybackHistoryRepository.IMPORTED_ORIGIN,
            )
        }
        val firstPlays = recapDao.firstPlaysBetween(range.first, end).associate { it.trackId to it.at }
        val stats = RecapCalculator.compute(events, firstPlays, range, zone)
        val ids = (stats.topTracks.map { it.first } + listOfNotNull(stats.discovery?.first, stats.topArtistTrack)).distinct()
        val tracks = if (ids.isEmpty()) emptyMap() else trackDao.getTracks(ids).map { it.toDomain() }.associateBy { it.id.value }
        Recap(
            period = period,
            minutes = stats.minutes,
            plays = stats.plays,
            distinctTracks = stats.distinctTracks,
            distinctArtists = stats.distinctArtists,
            topArtists = stats.topArtists,
            topTracks = stats.topTracks.mapNotNull { it.resolve(tracks) },
            topGenres = stats.topGenres,
            averageBpm = stats.averageBpm,
            favoriteHour = stats.favoriteHour,
            discovery = stats.discovery?.resolve(tracks),
            newTracks = stats.newTracks,
            favoriteMonth = stats.favoriteMonth,
            longestStreakDays = stats.longestStreakDays,
            topArtistTrack = stats.topArtistTrack?.let(tracks::get),
        )
    }

    private fun Pair<Long, RecapCount>.resolve(tracks: Map<Long, Track>): RecapTrack? =
        tracks[first]?.let { RecapTrack(it, second.plays, second.minutes) }

    private companion object {
        const val MS_PER_HOUR = 3_600_000L

        /** Año más reciente primero y, dentro del año, el mes más reciente primero. */
        val NEWEST_FIRST = compareByDescending<RecapPeriod> { it.year }.thenByDescending { it.month ?: 0 }
    }
}
