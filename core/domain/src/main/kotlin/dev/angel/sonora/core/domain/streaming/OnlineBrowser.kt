package dev.angel.sonora.core.domain.streaming

import dev.angel.sonora.core.domain.model.RemoteTrack

/** Un álbum (o sencillo/EP) de YouTube Music; [url] es su lista ("…/playlist?list=OLAK…"). */
data class OnlineAlbum(val url: String, val title: String, val artist: String, val artworkUrl: String? = null)

/** Un artista de YouTube Music. */
data class OnlineArtist(val url: String, val name: String, val artworkUrl: String? = null)

data class OnlineAlbumDetail(val album: OnlineAlbum, val tracks: List<RemoteTrack>)

/**
 * Álbumes y artistas en línea para la búsqueda (ADR 0030). Vacío si YouTube está apagado en los ajustes; lanza
 * excepción si no hay red o la plataforma no respondió.
 */
interface OnlineBrowser {
    suspend fun albums(query: String): List<OnlineAlbum>

    suspend fun artists(query: String): List<OnlineArtist>

    /** Las canciones de un álbum, en orden. */
    suspend fun album(url: String): OnlineAlbumDetail
}
