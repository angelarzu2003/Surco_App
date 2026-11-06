package dev.angel.sonora.core.domain.recommendation

import dev.angel.sonora.core.domain.model.Track

/**
 * Sugerencias de la cola, en línea y del mismo género (o estilo) que lo que suena, por páginas para ir cargando al
 * bajar. Nunca del teléfono ni las que ya están en las semillas.
 * - [popular] = "Música conocida": los éxitos de esos artistas, de artistas parecidos y del género.
 * - Si no, "Por descubrir": del mismo estilo pero más al azar (lo que la plataforma relaciona, canciones menos
 *   conocidas de artistas parecidos).
 */
interface GenreDiscovery {
    /** Página [page] (desde 0); vacía cuando ya no hay más o no hay red. */
    suspend fun page(seeds: List<Track>, page: Int, popular: Boolean = false): List<Track>
}
