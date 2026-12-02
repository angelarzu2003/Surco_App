package dev.angel.sonora.core.domain.recommendation

import dev.angel.sonora.core.domain.model.Track

/** El nombre real de una canción del teléfono, confirmado en internet: artista, título y su video de YouTube. */
data class SongIdentity(val artist: String, val title: String, val youtubeId: String?)

/**
 * Descifrar el nombre real de las canciones del teléfono ("ed_sheeran_shape_on_you_(vmuzice.com)_1" → Shape of You · Ed
 * Sheeran), independiente del mapa de la IA: se limpia el nombre, se busca en internet y se confirma por palabras y
 * duración. La IA busca después por esa identidad (ADR 0035); "Limpiar nombres" la propone para cambiar el nombre.
 */
interface SongIdentities {
    /** La identidad ya encontrada (sin red); null si todavía no se busca o no se encontró. */
    fun known(track: Track): SongIdentity?

    /** La busca en internet (una vez por nombre; lo que no se encontró se vuelve a intentar a los días). */
    suspend fun identify(track: Track): SongIdentity?

    /**
     * Identifica hasta [limit] de [tracks] que falten (las del teléfono) y anota en el registro de diagnóstico cuántas
     * tienen ya su nombre real (solo números).
     */
    suspend fun identifyAll(tracks: List<Track>, limit: Int) = Unit

    /** ¿El nombre que tiene [track] ahora se lo puso "Limpiar nombres"? (Para "Restaurar nombres originales".) */
    fun renamedByCleanup(track: Track): Boolean = false

    companion object {
        val NONE: SongIdentities = object : SongIdentities {
            override fun known(track: Track): SongIdentity? = null

            override suspend fun identify(track: Track): SongIdentity? = null
        }
    }
}
