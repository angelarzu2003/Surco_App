package dev.angel.sonora.core.domain.repository

/**
 * El género de cada artista, para la música del teléfono que no trae la etiqueta de género: se aprende al reconocer
 * canciones (iTunes lo da junto con la carátula) o se pregunta una sola vez por artista ([ArtistGenreSource]). Se guarda
 * aparte: nunca toca los archivos de música y sobrevive a "Volver a escanear".
 */
interface ArtistGenreStore {
    /** Artista ([artistGenreKey]) → género tal como lo da el catálogo ("Latin", "reggaeton, latin"); solo los conocidos. */
    suspend fun all(): Map<String, String>

    /** Ya se sabe su género o se preguntó hace poco sin respuesta: no hace falta volver a preguntar. */
    suspend fun asked(artist: String): Boolean

    /** Guarda [genre] para [artist]; null = se preguntó y nadie lo sabe (un género ya conocido no se borra). */
    suspend fun remember(artist: String, genre: String?)
}

/** Dónde preguntar el género de un artista (Last.fm, iTunes). Solo viaja el nombre del artista. */
interface ArtistGenreSource {
    /** Uno o varios géneros separados por comas, del más al menos claro; null si no lo conoce o no hay red. */
    suspend fun genreOf(artist: String): String?
}

/** Cómo se guarda cada artista: sin espacios de más y en minúsculas. */
fun artistGenreKey(artist: String): String = artist.trim().lowercase()
