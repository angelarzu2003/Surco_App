package dev.angel.sonora.core.domain.model

/**
 * Buscar dentro de una lista ya abierta: cada palabra escrita (la última puede ir a medias) está en el título, el artista o
 * el álbum, sin importar acentos, mayúsculas ni el orden. Los textos se preparan una sola vez y no en cada letra.
 */
class ListSearch(private val tracks: List<Track>) {

    private val texts by lazy { tracks.map { " " + SearchRelevance.normalize("${it.title} ${it.artist} ${it.album}") } }

    /** Las posiciones en la lista, en su orden. */
    fun find(query: String): List<Int> {
        val words = SearchRelevance.normalize(query).split(' ').filter { it.isNotEmpty() }
        // Solo símbolos ("$$$", "★"): tal cual en el título.
        if (words.isEmpty()) return tracks.indices.filter { query.isNotBlank() && query.trim() in tracks[it].title }
        // Al principio de una palabra: "sol" da con "Sol de abril" y no con "Consolación".
        return tracks.indices.filter { index -> words.all { " $it" in texts[index] } }
    }
}
