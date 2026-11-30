package dev.angel.sonora.engine.recommender.ia

/**
 * Qué se queda de las vecinas que encontró la IA para "Descubre con IA" (ADR 0035): nada hecho con IA, nada de los
 * artistas que ya escuchas (es para descubrir) y como mucho [PER_ARTIST] canciones de cada artista nuevo.
 */
internal object IaDiscovery {
    const val PER_ARTIST = 2

    fun pick(songs: List<IaSong>, history: List<IaPlay>, aiArtists: Set<String>, limit: Int): List<IaSong> {
        val known = history.flatMapTo(HashSet()) { listOf(IaKeys.clave(it.track.artist), IaKeys.mainArtist(it.track.artist)) }
        val perArtist = HashMap<String, Int>()
        return songs.asSequence()
            .filterNot { it.aiMade }
            .filter { song ->
                listOf(IaKeys.clave(song.artist), IaKeys.mainArtist(song.artist)).none { it in aiArtists || it in known }
            }
            .filter { song ->
                val main = IaKeys.mainArtist(song.artist)
                val count = perArtist.getOrDefault(main, 0)
                (count < PER_ARTIST).also { if (it) perArtist[main] = count + 1 }
            }
            .take(limit)
            .toList()
    }
}
