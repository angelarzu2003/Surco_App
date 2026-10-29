package dev.angel.sonora.core.data.history

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.SignalDao
import dev.angel.sonora.core.database.entity.PlayEventEntity
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.repository.PlaybackHistoryRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Singleton
class RoomPlaybackHistoryRepository @Inject constructor(
    private val signalDao: SignalDao,
    private val settings: SettingsRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) : PlaybackHistoryRepository {

    /** Con el historial en pausa ("Tus datos") no se guarda nada. */
    override suspend fun record(event: PlayEvent) = withContext(io) {
        if (settings.settings.first().recommendations.historyPaused) return@withContext
        signalDao.insertPlayEvent(
            PlayEventEntity(
                trackId = event.trackId.value,
                startedAt = event.startedAtMs,
                listenedMs = event.listenedMs,
                fraction = event.fraction,
                endReason = event.endReason.name,
                origin = event.origin.name,
                output = event.output.name,
            ),
        )
    }
}
