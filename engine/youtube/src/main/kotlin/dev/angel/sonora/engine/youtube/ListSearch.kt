package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.RemoteTrack
import kotlinx.coroutines.CancellationException

/** Si YouTube dejó de contestar, insistir con cientos de canciones más solo alarga el bloqueo. */
private const val GIVE_UP_AFTER = 12

/** Lo que se encontró de una lista. [unanswered]: alguna canción se quedó sin buscar porque YouTube no contestó. */
internal class SearchedSongs(val found: List<RemoteTrack>, val unanswered: Boolean)

/**
 * Las canciones de una lista importada, en su orden. Una búsqueda que falla deja fuera solo esa canción; tras
 * [GIVE_UP_AFTER] seguidas ya no se busca, pero entran las que no hace falta buscar ([needsSearch]).
 */
internal suspend fun <T> findEach(
    wanted: List<T>,
    onProgress: suspend (done: Int, total: Int) -> Unit,
    needsSearch: (T) -> Boolean = { true },
    find: suspend (T) -> RemoteTrack?,
): SearchedSongs {
    val found = mutableListOf<RemoteTrack>()
    var failedInARow = 0
    var unanswered = false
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
                unanswered = true
            }
        }
        onProgress(index + 1, wanted.size)
    }
    return SearchedSongs(found, unanswered)
}
