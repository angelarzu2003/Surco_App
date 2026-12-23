package dev.angel.sonora.core.data.library

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.QuickAccessDao
import dev.angel.sonora.core.database.entity.QuickAccessPinEntity
import dev.angel.sonora.core.domain.repository.BlockedArtists
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Se guardan en la tabla del antiguo Acceso rápido con el prefijo `hidden:artist:`: ahí quedaron los que se quitaron a
 * mano en versiones anteriores, y así siguen sin recomendarse sin migrar la base.
 */
class RoomBlockedArtists @Inject constructor(private val dao: QuickAccessDao, @IoDispatcher private val io: CoroutineDispatcher) :
    BlockedArtists {

    override suspend fun all(): Set<String> = withContext(io) {
        dao.observePins().first().map { it.key }.filter { it.startsWith(PREFIX) }.mapTo(HashSet()) { it.removePrefix(PREFIX) }
    }

    override suspend fun block(artist: String) = withContext(io) {
        val key = ARTIST + artist.trim()
        dao.unpin(key)
        dao.pin(QuickAccessPinEntity(HIDDEN + key, System.currentTimeMillis()))
    }

    private companion object {
        const val HIDDEN = "hidden:"
        const val ARTIST = "artist:"
        const val PREFIX = HIDDEN + ARTIST
    }
}
