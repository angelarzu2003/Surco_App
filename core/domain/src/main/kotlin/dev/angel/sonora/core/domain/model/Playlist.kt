package dev.angel.sonora.core.domain.model

@JvmInline
value class PlaylistId(val value: Long)

data class Playlist(
    val id: PlaylistId,
    val name: String,
    val description: String,
    val coverUri: String?,
    val trackCount: Int,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    /** Hasta 4 portadas distintas para el collage de la cabecera. */
    val previewArtwork: List<String>,
    /** Enlace de la lista de YouTube Music o Spotify de la que se importó; null si es propia. */
    val sourceUrl: String? = null,
) {
    /** Lo que se muestra: la portada elegida por el usuario o, si no hay, el collage. */
    val artwork: List<String> get() = coverUri?.let(::listOf) ?: previewArtwork
}

/** Una fila de la lista. La misma canción puede aparecer más de una vez, por eso tiene su propio id. */
data class PlaylistEntry(val entryId: Long, val position: Double, val track: Track)

/** Lo que se necesita para deshacer el borrado de una lista; [removed]: ver `PlaylistRepository.removedSongs`. */
data class PlaylistSnapshot(val playlist: Playlist, val entries: List<PlaylistEntry>, val removed: Set<String> = emptySet())

sealed interface AddToPlaylistResult {
    data class Added(val count: Int) : AddToPlaylistResult

    /** Algunas canciones ya estaban; no se agregó nada hasta que el usuario confirme. */
    data class Duplicates(val duplicateTrackIds: Set<TrackId>) : AddToPlaylistResult
}
