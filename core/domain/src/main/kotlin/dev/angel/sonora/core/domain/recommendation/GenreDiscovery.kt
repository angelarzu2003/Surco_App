package dev.angel.sonora.core.domain.recommendation

import dev.angel.sonora.core.domain.model.Track

/**
 * "Música por descubrir" en la cola: canciones en línea del mismo género (o estilo) que lo que suena, por páginas
 * para ir cargando al bajar. Nunca del teléfono ni las que ya están en las semillas.
 */
interface GenreDiscovery {
    /** Página [page] (desde 0); vacía cuando ya no hay más o no hay red. */
    suspend fun page(seeds: List<Track>, page: Int): List<Track>
}
