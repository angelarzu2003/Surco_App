package dev.angel.sonora.core.domain.repository

/**
 * Artistas que el usuario no quiere que se le recomienden ("No recomendar a este artista" en el menú de una canción, o
 * "Quitar de Acceso rápido" de un artista): no salen en Inicio, en los mixes, en la radio ni en lo que sigue solo.
 */
interface BlockedArtists {
    /** Los nombres tal como se guardaron. */
    suspend fun all(): Set<String>

    suspend fun block(artist: String)

    companion object {
        /** Sin artistas bloqueados (pruebas y quien no lo necesite). */
        val NONE = object : BlockedArtists {
            override suspend fun all(): Set<String> = emptySet()

            override suspend fun block(artist: String) = Unit
        }
    }
}
