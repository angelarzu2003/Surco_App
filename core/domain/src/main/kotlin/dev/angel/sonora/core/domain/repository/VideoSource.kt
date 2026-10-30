package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoResult

/** Videos de YouTube (función oculta): buscar por nombre y obtener las calidades de uno. */
interface VideoSource {
    /** Videos (no canciones de YouTube Music) para [query]. */
    suspend fun search(query: String): List<VideoResult>

    /** Título, calidades, sonido y relacionados del video [id]; lanza una excepción si no se puede ver. */
    suspend fun details(id: String): VideoDetails
}
