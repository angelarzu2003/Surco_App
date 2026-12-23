package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.ArtworkSearch
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.repository.SongQuery
import dev.angel.sonora.engine.streaming.artwork.SongNameParser
import java.io.IOException

/**
 * Portada para las canciones descargadas que llegaron sin ella (su catálogo no la dio): se busca por nombre y artista,
 * igual que la de los archivos del teléfono. Antes se quedaban con la nota musical para siempre, incluso con internet.
 */
class MissingCoverFinder(private val search: () -> ArtworkSearch, private val tracks: RemoteTrackRepository) {

    /** Ya preguntadas mientras la app está abierta: la que no existe no se vuelve a buscar en cada cambio de red. */
    private val asked = HashSet<TrackId>()

    suspend fun find(songs: List<Track>) {
        for (song in songs) {
            if (song.id in asked || song.artist.isBlank()) continue
            val match = try {
                search().identify(SongQuery(song.title, song.artist, song.album, song.durationMs))
            } catch (
                // Ningún catálogo respondió: con la próxima red se intenta otra vez.
                e: IOException,
            ) {
                Faults.note(ErrorCode.DOWNLOAD_COVER, e)
                return
            }
            asked += song.id
            // La búsqueda también acepta la misma canción de otro artista; aquí una portada ajena sería peor que ninguna.
            if (match != null && match.artworkUrl.isNotBlank() && sameArtist(song.artist, match.artist)) {
                tracks.setMissingArtwork(song.id, match.artworkUrl)
            }
        }
    }

    private fun sameArtist(one: String, other: String): Boolean {
        val a = SongNameParser.words(one)
        val b = SongNameParser.words(other)
        return a.isNotEmpty() && b.isNotEmpty() && (a.containsAll(b) || b.containsAll(a))
    }
}
