package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.engine.recommender.ia.IaKeys
import dev.angel.sonora.engine.recommender.ia.IaPlay
import dev.angel.sonora.engine.recommender.ia.IaSong
import dev.angel.sonora.engine.recommender.ia.youtubeId

/**
 * Las reglas de las funciones nuevas con la IA (mejoras 5.2 y 5.3, ADR 0040) que no necesitan Android ni el modelo:
 * así se prueban en la PC.
 */
internal object IaStations {
    /** Radio de un artista: como mucho 1 de cada [ARTIST_EVERY] canciones es suya. */
    const val ARTIST_EVERY = 3

    /** Canciones de la playlist que se miran (las últimas): la torre usa las últimas 50 que estén en el mapa. */
    const val PLAYLIST_LOOKUP = 200

    /** Con menos canciones de la playlist en el mapa, "Sugerir canciones" no tiene de dónde sacar. */
    const val MIN_PLAYLIST_IN_MAP = 3

    /** Entre canción y canción de una playlist (o de las semillas de un artista): `IaKeys.timeStep(200 s)` = escalón 10. */
    const val STEP_10_MS = 200_000L

    /**
     * Radio de [artist]: sus canciones van en los lugares 1, 4, 7… (como mucho 1 de cada 3) y las demás, de artistas
     * parecidos, en su orden. Si no quedan de otros, se termina: no se rellena con más del propio artista.
     */
    fun artistShare(items: List<Recommendation>, artist: String): List<Recommendation> {
        val key = IaKeys.mainArtist(artist)
        val (own, others) = items.partition { IaKeys.mainArtist(it.track.artist) == key }
        val ownLeft = ArrayDeque(own)
        val othersLeft = ArrayDeque(others)
        val result = ArrayList<Recommendation>(items.size)
        while (true) {
            val ownTurn = result.size % ARTIST_EVERY == 0 && ownLeft.isNotEmpty()
            result += when {
                ownTurn -> ownLeft.removeFirst()
                othersLeft.isNotEmpty() -> othersLeft.removeFirst()
                else -> break
            }
        }
        return result
    }

    /** "Sugerir canciones": nada que ya esté en la playlist ni otra versión de ello (remaster, en vivo…), sin repetir. */
    fun notInPlaylist(songs: List<IaSong>, playlist: List<Track>): List<IaSong> {
        val versions = playlist.mapTo(HashSet()) { IaKeys.version(it.artist, it.title) }
        val videos = playlist.mapNotNullTo(HashSet()) { it.youtubeId() }
        return songs.filter { song -> song.youtubeId !in videos && IaKeys.version(song.artist, song.title) !in versions }
            .distinctBy { IaKeys.version(it.artist, it.title) }
    }

    /** La playlist como historial para la torre del usuario: en su orden, con escalón 10 entre todas (5.3). */
    fun playlistHistory(tracks: List<Track>, nowMs: Long): List<IaPlay> {
        val last = tracks.takeLast(PLAYLIST_LOOKUP)
        return last.mapIndexed { i, track -> IaPlay(track, nowMs - (last.size - 1 - i) * STEP_10_MS, durationMs = 0) }
    }
}
