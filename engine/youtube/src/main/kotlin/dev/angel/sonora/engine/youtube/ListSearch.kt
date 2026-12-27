package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.RemoteTrack
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** Si YouTube dejó de contestar, insistir con cientos de canciones más solo alarga el bloqueo. */
private const val GIVE_UP_AFTER = 12

/**
 * Las canciones de una lista importada, en su orden. Una búsqueda que falla deja fuera solo esa canción; tras
 * [GIVE_UP_AFTER] seguidas ya no se busca, pero entran las que no hace falta buscar ([needsSearch]). Si YouTube no contesta
 * y no hay ninguna, el que falla es el enlace.
 */
internal suspend fun <T> findEach(
    wanted: List<T>,
    onProgress: suspend (done: Int, total: Int) -> Unit,
    needsSearch: (T) -> Boolean = { true },
    find: suspend (T) -> RemoteTrack?,
): List<RemoteTrack> {
    val found = mutableListOf<RemoteTrack>()
    var failedInARow = 0
    var failure: Exception? = null
    wanted.forEachIndexed { index, song ->
        val search = needsSearch(song)
        if (!search || failedInARow < GIVE_UP_AFTER) {
            try {
                find(song)?.let(found::add)
                if (search) failedInARow = 0
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.PLAYLIST_LINK, e)
                failedInARow++
                failure = e
            }
        }
        onProgress(index + 1, wanted.size)
    }
    if (found.isEmpty() && failedInARow > 0) throw IOException("YouTube no contestó a las búsquedas", failure)
    return found
}
