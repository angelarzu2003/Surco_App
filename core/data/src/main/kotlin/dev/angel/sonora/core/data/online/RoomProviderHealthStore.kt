package dev.angel.sonora.core.data.online

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.StreamingDao
import dev.angel.sonora.core.database.entity.ProviderEventEntity
import dev.angel.sonora.core.domain.model.ProviderEvent
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.repository.ProviderHealthStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class RoomProviderHealthStore @Inject constructor(private val dao: StreamingDao, @IoDispatcher private val io: CoroutineDispatcher) :
    ProviderHealthStore {

    override suspend fun record(event: ProviderEvent) = withContext(io) {
        dao.insertEvent(
            ProviderEventEntity(
                provider = event.provider.key,
                at = event.atMs,
                success = event.success,
                latencyMs = event.latencyMs,
                // Solo el tipo de error, nunca URLs (pueden llevar firmas).
                error = event.error?.take(MAX_ERROR_LENGTH),
            ),
        )
    }

    override suspend fun since(epochMs: Long): List<ProviderEvent> = withContext(io) {
        dao.eventsSince(epochMs).mapNotNull { it.toDomain() }
    }

    override fun observeSince(epochMs: Long): Flow<List<ProviderEvent>> =
        dao.observeEventsSince(epochMs).map { rows -> rows.mapNotNull { it.toDomain() } }

    override suspend fun deleteBefore(epochMs: Long) = withContext(io) { dao.deleteEventsBefore(epochMs) }

    private companion object {
        const val MAX_ERROR_LENGTH = 120
    }
}

private fun ProviderEventEntity.toDomain(): ProviderEvent? =
    ProviderId.fromKey(provider)?.let { ProviderEvent(it, at, success, latencyMs, error) }
