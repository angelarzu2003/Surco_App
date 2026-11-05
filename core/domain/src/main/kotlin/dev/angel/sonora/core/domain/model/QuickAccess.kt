package dev.angel.sonora.core.domain.model

import kotlin.math.pow

/** A dónde lleva un elemento de "Acceso rápido". */
sealed interface QuickAccessTarget {
    /** Clave estable para fijarlo ("playlist:3", "album:12", "artist:Joji", "liked"). */
    val key: String

    data class PlaylistTarget(val id: PlaylistId) : QuickAccessTarget {
        override val key get() = "playlist:${id.value}"
    }

    data class AlbumTarget(val albumId: Long) : QuickAccessTarget {
        override val key get() = "album:$albumId"
    }

    data class ArtistTarget(val name: String) : QuickAccessTarget {
        override val key get() = "artist:$name"
    }

    data object LikedTarget : QuickAccessTarget {
        override val key get() = "liked"
    }
}

/** Una portada de "Acceso rápido" con su nombre debajo; [subtitle] es el artista de un álbum. */
data class QuickAccessItem(
    val target: QuickAccessTarget,
    val title: String,
    val subtitle: String? = null,
    val artwork: List<String> = emptyList(),
    val pinned: Boolean = false,
)

/** Una escucha con su álbum y artista (para saber qué se escucha seguido). */
data class PlayContext(
    val trackId: TrackId,
    val atMs: Long,
    val albumId: Long?,
    val album: String,
    val artist: String,
    val artworkUri: String?,
)

/**
 * El orden de "Acceso rápido" (ADR 0031), como en YouTube Music: primero lo fijado (en el orden en que se fijó) y luego
 * lo que más se escucha últimamente. Cada escucha pesa la mitad cada 7 días. Una lista suma las escuchas de sus
 * canciones. Con poco historial se completa con las listas más recientes.
 */
object QuickAccessRanking {
    const val MAX_ITEMS = 27
    const val HALF_LIFE_MS = 7L * 24 * 60 * 60 * 1000
    private const val MIN_ITEMS = 9
    private const val MIN_ARTIST_SONGS = 2

    fun rank(sources: QuickAccessSources): List<QuickAccessItem> {
        val playlists = sources.playlists
        val pins = sources.pins
        val weights = sources.plays.map { it to 0.5.pow((sources.nowMs - it.atMs).coerceAtLeast(0).toDouble() / HALF_LIFE_MS) }
        val candidates = mutableMapOf<String, Pair<QuickAccessItem, Double>>()
        fun add(item: QuickAccessItem, score: Double) {
            val current = candidates[item.target.key]
            if (current == null || current.second < score) candidates[item.target.key] = item to score
        }
        weights.filter { (play, _) -> play.albumId != null && play.album.isNotBlank() }
            .groupBy { (play, _) -> play.albumId!! }
            .forEach { (albumId, group) ->
                val newest = group.first().first
                val item =
                    QuickAccessItem(QuickAccessTarget.AlbumTarget(albumId), newest.album, newest.artist, listOfNotNull(newest.artworkUri))
                add(item, group.sumOf { it.second })
            }
        weights.filter { (play, _) -> play.artist.isNotBlank() }
            .groupBy { (play, _) -> play.artist }
            // Un canal que subió un solo video ("bayam400") no es un artista: hacen falta 2 canciones distintas.
            .filterValues { group -> group.map { it.first.trackId }.distinct().size >= MIN_ARTIST_SONGS }
            .forEach { (artist, group) ->
                val item =
                    QuickAccessItem(QuickAccessTarget.ArtistTarget(artist), artist, null, listOfNotNull(group.first().first.artworkUri))
                add(item, group.sumOf { it.second })
            }
        playlists.forEach { playlist ->
            val ids = sources.playlistTracks[playlist.id].orEmpty()
            val artwork = listOfNotNull(playlist.coverUri).ifEmpty { playlist.previewArtwork }
            add(
                QuickAccessItem(QuickAccessTarget.PlaylistTarget(playlist.id), playlist.name, null, artwork),
                weights.filter {
                    it.first.trackId in
                        ids
                }.sumOf { it.second },
            )
        }
        val likedScore = weights.filter { it.first.trackId in sources.liked }.sumOf { it.second }
        if (sources.liked.isNotEmpty()) add(QuickAccessItem(QuickAccessTarget.LikedTarget, ""), likedScore)

        val pinned = pins.mapNotNull { key -> candidates[key]?.first?.copy(pinned = true) }
        val pinnedKeys = pins.toSet()
        val rest = candidates.values.filter { it.first.target.key !in pinnedKeys }
        val used = rest.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
        // Sin escuchas todavía: las listas (las más nuevas primero) para que la sección no quede vacía.
        val filler = if (pinned.size + used.size >= MIN_ITEMS) {
            emptyList()
        } else {
            playlists.sortedByDescending { it.updatedAtMs }
                .map { QuickAccessTarget.PlaylistTarget(it.id).key }
                .filter { key -> key !in pinnedKeys && used.none { it.target.key == key } }
                .mapNotNull { candidates[it]?.first }
        }
        return (pinned + used + filler).take(MAX_ITEMS)
    }
}

/** Lo que se necesita para ordenar "Acceso rápido"; [pins] son claves en el orden en que se fijaron. */
data class QuickAccessSources(
    val plays: List<PlayContext>,
    val playlists: List<Playlist>,
    val playlistTracks: Map<PlaylistId, Set<TrackId>>,
    val liked: Set<TrackId>,
    val pins: List<String>,
    val nowMs: Long,
)
