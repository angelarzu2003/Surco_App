package dev.angel.sonora.core.data.online

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.StreamingDao
import dev.angel.sonora.core.database.entity.LyricsOffsetEntity
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.LyricsOffsets
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class RoomLyricsOffsets @Inject constructor(private val dao: StreamingDao, @IoDispatcher private val io: CoroutineDispatcher) :
    LyricsOffsets {

    override fun observe(id: TrackId): Flow<Long> = dao.observeLyricsOffset(id.value).map { it ?: 0L }.distinctUntilChanged()

    override suspend fun set(id: TrackId, offsetMs: Long) = withContext(io) {
        if (offsetMs == 0L) dao.deleteLyricsOffset(id.value) else dao.upsertLyricsOffset(LyricsOffsetEntity(id.value, offsetMs))
    }
}
