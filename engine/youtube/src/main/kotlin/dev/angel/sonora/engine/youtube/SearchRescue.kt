package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SearchRelevance

/**
 * Cuándo sumar los videos de YouTube Music a la búsqueda de canciones, y cómo. La de canciones es la buena (audio de
 * la canción, sin videoclip), pero a veces no trae una que existe; YouTube sí sabe quién canta un video aunque su
 * título no lo diga ("ブルーチーズ - Blue Cheese" subido por muque, con Mulasaki Ima), así que su orden vale.
 */
internal object SearchRescue {
    /** Cuántos de los primeros de cada lista se intercalan: lo que YouTube puso arriba en cada una. */
    private const val TOP = 3

    /** Ninguna canción tiene todas las palabras buscadas (ni en el título ni en el artista). */
    fun needsVideos(query: String, songs: List<RemoteTrack>): Boolean =
        songs.none { SearchRelevance.score(query, it.title, it.artist) >= SearchRelevance.ALL_WORDS }

    /**
     * Video, canción, video, canción… con los [TOP] primeros de cada una; luego el resto de las canciones. De los
     * videos solo esos: más abajo vienen covers y canales de letras, que la búsqueda de canciones no trae.
     */
    fun withVideos(songs: List<RemoteTrack>, videos: List<RemoteTrack>, limit: Int): List<RemoteTrack> {
        val mixed = buildList {
            for (index in 0 until TOP) {
                videos.getOrNull(index)?.let(::add)
                songs.getOrNull(index)?.let(::add)
            }
            addAll(songs.drop(TOP))
        }
        return mixed.distinctBy { it.sourceId }.take(limit)
    }
}
