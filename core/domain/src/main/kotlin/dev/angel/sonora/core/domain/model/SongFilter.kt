package dev.angel.sonora.core.domain.model

/**
 * Lo que no es una canción en una búsqueda: audios de menos de un minuto (notas de voz, tonos, avances) y títulos de
 * avance o Short. La duración 0 (desconocida) no descarta nada.
 */
object SongFilter {
    const val MIN_SONG_MS = 60_000L

    /** Casi ninguna canción pasa de aquí ("Echoes" dura 23 minutos, pero lo común de 15 en adelante son mezclas). */
    const val MAX_SONG_MS = 15 * 60_000L
    private val LONG_MIX = Regex(
        """(?i)\b(\d+ ?(hours?|hrs?|horas?)|full album|[áa]lbum completo|disco completo|playlist|megamix|dj set|non-?stop mix)\b""",
    )
    private val NOT_A_SONG = Regex("""(?i)(#shorts?\b|\bpreview\b|\bteaser\b|\bsnippet\b|\badelanto\b|\bavance\b)""")

    fun isSong(title: String, durationMs: Long): Boolean =
        (durationMs <= 0 || durationMs >= MIN_SONG_MS) && !NOT_A_SONG.containsMatchIn(title)

    /**
     * Una mezcla de una hora, un disco entero o una lista en un solo audio: dura más que [maxMs] o lo dice su título ("mix"
     * solo no: "Extended Mix" es una canción).
     */
    fun isLongMix(title: String, durationMs: Long, maxMs: Long = MAX_SONG_MS): Boolean =
        durationMs > maxMs || LONG_MIX.containsMatchIn(title)

    fun songs(tracks: List<Track>): List<Track> = tracks.filter { isSong(it.title, it.durationMs) }

    fun remoteSongs(tracks: List<RemoteTrack>): List<RemoteTrack> = tracks.filter { isSong(it.title, it.durationMs) }
}
