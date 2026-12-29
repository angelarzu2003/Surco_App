package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.model.SharedMusic
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.LinkedPlaylist
import dev.angel.sonora.core.domain.repository.PlaylistLinkReader
import dev.angel.sonora.core.domain.repository.SongFinder
import dev.angel.sonora.core.domain.repository.resolve
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Listas compartidas desde otro Surco ([SharedMusic.playlistText]): el texto completo con varias canciones, cada una
 * con su enlace ([resolve]). Las que no aparecen se omiten.
 */
@Singleton
class SharedListReader @Inject constructor(private val finder: SongFinder) : PlaylistLinkReader {

    /** Solo el texto con al menos dos canciones: un enlace suelto de una canción se reproduce, no se importa. */
    override fun supports(link: String): Boolean = (SharedMusic.parse(link)?.songs?.size ?: 0) >= 2

    override val keepsSource: Boolean = false

    override suspend fun read(link: String, have: List<Track>, onProgress: suspend (done: Int, total: Int) -> Unit): LinkedPlaylist {
        val shared = SharedMusic.parse(link) ?: throw IOException("No es una lista compartida desde Surco")
        // Con su enlace no hace falta buscarla: entra aunque YouTube no conteste.
        val searched = findEach(shared.songs, onProgress, needsSearch = { it.youtubeId == null }) { finder.resolve(it) }
        return LinkedPlaylist(shared.name.orEmpty(), searched.found, shared.songs.size, searched.unanswered)
    }
}
