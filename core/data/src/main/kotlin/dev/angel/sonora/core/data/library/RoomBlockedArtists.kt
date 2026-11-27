package dev.angel.sonora.core.data.library

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.QuickAccessDao
import dev.angel.sonora.core.database.entity.QuickAccessPinEntity
import dev.angel.sonora.core.domain.model.QuickAccessTarget
import dev.angel.sonora.core.domain.repository.BlockedArtists
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Se guardan junto a lo quitado de Acceso rápido (misma tabla, prefijo `hidden:artist:`): quitar a un artista de Acceso
 * rápido también deja de recomendarlo, y bloquearlo desde una canción lo quita de Acceso rápido. Sin migrar la base.
 */
class RoomBlockedArtists @Inject constructor(private val dao: QuickAccessDao, @IoDispatcher private val io: CoroutineDispatcher) :
    BlockedArtists {

    override suspend fun all(): Set<String> = withContext(io) {
        dao.observePins().first().map { it.key }.filter { it.startsWith(PREFIX) }.mapTo(HashSet()) { it.removePrefix(PREFIX) }
    }

    override suspend fun block(artist: String) = withContext(io) {
        val target = QuickAccessTarget.ArtistTarget(artist.trim())
        dao.unpin(target.key)
        dao.pin(QuickAccessPinEntity(HIDDEN + target.key, System.currentTimeMillis()))
    }

    private companion object {
        const val HIDDEN = "hidden:"
        val PREFIX = HIDDEN + QuickAccessTarget.ArtistTarget("").key
    }
}
