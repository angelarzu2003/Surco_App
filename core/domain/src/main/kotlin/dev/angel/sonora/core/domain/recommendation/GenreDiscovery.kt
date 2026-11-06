package dev.angel.sonora.core.domain.recommendation

import dev.angel.sonora.core.domain.model.Track

/**
 * Sugerencias de la cola, en línea y del mismo género (o estilo) que lo que suena, por páginas para ir cargando al
 * bajar. Nunca del teléfono ni las que ya están en las semillas.
 * - [popular] = "Música popular": lo más escuchado (millones de vistas) del género, de esos artistas y de parecidos.
 * - Si no, "Por descubrir": lo más cercano a la cola (lo que la plataforma relaciona con sus canciones, canciones
 *   menos conocidas de artistas parecidos), de lo más a lo menos cercano.
 */
interface GenreDiscovery {
    /** Página [page] (desde 0); vacía cuando ya no hay más o no hay red. */
    suspend fun page(seeds: List<Track>, page: Int, popular: Boolean = false): List<Track>
}
