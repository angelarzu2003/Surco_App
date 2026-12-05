package dev.angel.sonora.core.data.online

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.StreamingDao
import dev.angel.sonora.core.database.entity.LyricsEntity
import dev.angel.sonora.core.domain.model.CachedLyrics
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.LyricsCache
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class RoomLyricsCache @Inject constructor(private val dao: StreamingDao, @IoDispatcher private val io: CoroutineDispatcher) : LyricsCache {

    override suspend fun get(id: TrackId): CachedLyrics? = withContext(io) {
        dao.getLyrics(id.value)?.let {
            CachedLyrics(it.synced, it.plain, it.instrumental, it.found, it.fetchedAt, LyricsSource.fromKey(it.source))
        }
    }

    override suspend fun put(id: TrackId, lyrics: CachedLyrics) = withContext(io) {
        dao.upsertLyrics(
            LyricsEntity(
                trackId = id.value,
                synced = lyrics.syncedLrc?.take(MAX_LYRICS_CHARS),
                plain = lyrics.plain?.take(MAX_LYRICS_CHARS),
                instrumental = lyrics.instrumental,
                found = lyrics.found,
                source = lyrics.source.key,
                fetchedAt = lyrics.fetchedAtMs,
            ),
        )
    }

    override suspend fun forgetMissing() = withContext(io) { dao.deleteMissingLyrics() }

    private companion object {
        /** Tope de seguridad (plan: "límites de tamaño a letras"): ninguna letra real se acerca. */
        const val MAX_LYRICS_CHARS = 64 * 1024
    }
}
