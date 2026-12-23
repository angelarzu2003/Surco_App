package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.ArtistGenreSource
import dev.angel.sonora.core.domain.repository.ArtistGenreStore
import dev.angel.sonora.core.domain.repository.artistGenreKey
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/**
 * La música sin etiqueta de género toma la de su artista ([ArtistGenreStore]): así entra en "Tus mixes" por género, en
 * "Música popular" y en lo demás que mira el género. Los artistas que faltan se preguntan en línea ([ArtistGenreSource])
 * de a pocos, empezando por los que más escuchas. Solo cambia la copia en memoria: los archivos no se tocan.
 */
internal class ArtistGenreFill @Inject constructor(private val store: ArtistGenreStore, private val source: ArtistGenreSource) {

    /** [tracks] con el género de su artista donde no traen uno. */
    suspend fun fill(tracks: List<Track>): List<Track> {
        if (tracks.none { it.genre.isNullOrBlank() }) return tracks
        val known = store.all()
        if (known.isEmpty()) return tracks
        return tracks.map { track ->
            if (!track.genre.isNullOrBlank()) track else genreFor(track.artist, known)?.let { track.copy(genre = it) } ?: track
        }
    }

    /**
     * Pregunta, una por una, por los primeros [limit] de [artists] que todavía no se preguntaron. Si no contestan (sin red,
     * o Android la corta al salir de la app) no se anota nada: antes quedaba como "nadie lo sabe" durante un mes.
     */
    suspend fun learn(artists: List<String>, limit: Int) {
        artists.filter { it.isNotBlank() }
            .distinctBy(::artistGenreKey)
            .filterNot { store.asked(it) }
            .take(limit)
            .forEach { artist ->
                val genre = try {
                    source.genreOf(artist)
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    Faults.note(ErrorCode.RECO_GENRES, e)
                    return
                }
                store.remember(artist, genre)
            }
    }

    companion object {
        private val SEPARATORS = Regex("\\s*(,|&|/|\\bfeat\\.?|\\bft\\.?|\\bx\\b)\\s*", RegexOption.IGNORE_CASE)

        /** El de "A, B feat. C" completo o, si no, el del primero de ellos que se conozca. */
        fun genreFor(artist: String, known: Map<String, String>): String? {
            val names = listOf(artist) + artist.split(SEPARATORS)
            val text = names.map(::artistGenreKey).filter { it.isNotEmpty() }.firstNotNullOfOrNull(known::get) ?: return null
            return pick(text)
        }

        /**
         * De "reggaeton, latin, trap latino" (del más al menos usado) se queda la primera que es un género de Explorar
         * ("reggaeton" → latino). Todo junto no sirve: "trap" haría pasar por hip hop lo que es reggaeton. Si ninguna lo
         * es ("anime"), la primera tal cual.
         */
        fun pick(text: String): String {
            val parts = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            return parts.firstOrNull { Genres.classify(it) != null } ?: parts.firstOrNull() ?: text
        }
    }
}
