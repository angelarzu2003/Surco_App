package dev.angel.sonora.core.domain.model

/**
 * Lo que no es una canción en una búsqueda: audios de menos de un minuto (notas de voz, tonos, avances) y títulos de
 * avance o Short. La duración 0 (desconocida) no descarta nada.
 */
object SongFilter {
    const val MIN_SONG_MS = 60_000L
    private val NOT_A_SONG = Regex("""(?i)(#shorts?\b|\bpreview\b|\bteaser\b|\bsnippet\b|\badelanto\b|\bavance\b)""")

    fun isSong(title: String, durationMs: Long): Boolean =
        (durationMs <= 0 || durationMs >= MIN_SONG_MS) && !NOT_A_SONG.containsMatchIn(title)

    fun songs(tracks: List<Track>): List<Track> = tracks.filter { isSong(it.title, it.durationMs) }

    fun remoteSongs(tracks: List<RemoteTrack>): List<RemoteTrack> = tracks.filter { isSong(it.title, it.durationMs) }
}
