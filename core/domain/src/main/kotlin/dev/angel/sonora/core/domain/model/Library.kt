package dev.angel.sonora.core.domain.model

data class AlbumSummary(val id: Long, val title: String, val artist: String, val trackCount: Int, val year: Int?, val artworkUri: String?)

data class ArtistSummary(val name: String, val trackCount: Int, val albumCount: Int, val artworkUri: String?)

data class GenreSummary(val name: String, val trackCount: Int, val artworkUri: String?)

data class FolderSummary(val path: String, val trackCount: Int, val artworkUri: String?) {
    val name: String get() = path.trimEnd('/').substringAfterLast('/').ifEmpty { path }
}

/** Qué subconjunto de la biblioteca se quiere ver. */
sealed interface TrackFilter {
    data object All : TrackFilter
    data object Liked : TrackFilter

    /** "Solo Hi-Res" del plan: sin pérdida con 24-bit o más de 48 kHz. */
    data object HiRes : TrackFilter
    data class Album(val albumId: Long) : TrackFilter
    data class Artist(val name: String) : TrackFilter
    data class Genre(val name: String) : TrackFilter
    data class Folder(val path: String) : TrackFilter
}

enum class TrackSort {
    TITLE,
    RECENTLY_ADDED,
    MOST_PLAYED,
}

data class PlaylistHit(val playlist: Playlist, val tracks: List<Track>)

data class SearchResults(
    val query: String,
    val tracks: List<Track>,
    val albums: List<AlbumSummary>,
    val artists: List<ArtistSummary>,
    val playlists: List<Playlist>,
    /** Listas que tienen alguna de las canciones encontradas, con esas canciones. */
    val playlistHits: List<PlaylistHit> = emptyList(),
    /** Lo que se buscó en su lugar, si lo escrito no está pero se parece a esto ("shakria" → "shakira"). */
    val similarTo: String? = null,
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty() && playlistHits.isEmpty()

    companion object {
        fun empty(query: String = "") = SearchResults(query, emptyList(), emptyList(), emptyList(), emptyList())
    }
}

sealed interface ScanState {
    data object Idle : ScanState
    data object Scanning : ScanState
    data class Done(val trackCount: Int, val added: Int, val removed: Int) : ScanState
    data class Failed(val error: AppError) : ScanState
}
