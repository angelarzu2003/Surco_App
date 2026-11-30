package dev.angel.sonora.core.domain.model

import kotlin.math.abs

/**
 * ¿Este resultado de internet es la canción del archivo? Para descifrar el nombre real de las canciones del teléfono
 * ("Limpiar nombres" y la identificación automática para la IA, ADR 0035).
 */
object SongMatch {

    /** Lo que se escoge: artista y título limpios, el video (si es de YouTube) y qué tan bien coincide. */
    data class Found(val artist: String, val title: String, val youtubeId: String?, val score: Float)

    /**
     * El mejor de [results] para el archivo [artist] / [title] (de [durationMs]); null si ninguno convence.
     *
     * - Casi todas las palabras del título del resultado (75 %) y la mitad de las de su artista tienen que estar en el
     *   nombre del archivo: "Shape of You" de Ed Sheeran sí; un cover de otro canal, no.
     * - Si además dura lo mismo (±3 s), basta con 60 % del título; y si el archivo no dice ningún artista, el título
     *   completo ("Everything In Its Right Place" → Radiohead).
     */
    fun best(artist: String, title: String, durationMs: Long, results: List<RemoteTrack>): Found? {
        val wanted = SongNames.words(SongNames.searchQuery(artist, title)).toSet()
        if (wanted.isEmpty()) return null
        val fileHasArtist = SongNames.cleanArtist(artist).isNotBlank() || SPLIT.containsMatchIn(SongNames.cleanTitle(title))
        return results.flatMap { result ->
            val sameLength = durationMs > 0 && result.durationMs > 0 && abs(durationMs - result.durationMs) <= SAME_LENGTH_MS
            SongNames.variants(result.artist, result.title).mapNotNull { (a, t) ->
                val cleanArtist = SongNames.cleanArtist(a)
                val cleanTitle = SongNames.cleanTitle(t)
                score(wanted, cleanArtist, cleanTitle, sameLength, fileHasArtist)?.let {
                    Found(cleanArtist, cleanTitle, result.sourceId.takeIf { result.source == TrackSource.YOUTUBE }, it)
                }
            }
        }.maxByOrNull { it.score }
    }

    private fun score(wanted: Set<String>, artist: String, title: String, sameLength: Boolean, fileHasArtist: Boolean): Float? {
        val titleWords = SongNames.words(title)
        val artistWords = SongNames.words(artist)
        // "Ed Sheeran - Shape of You" como título no: el artista va aparte.
        if (titleWords.isEmpty() || artistWords.isEmpty() || titleWords.containsAll(artistWords)) return null
        val titleHit = titleWords.count { it in wanted }.toFloat() / titleWords.size
        val artistHit = artistWords.count { it in wanted }.toFloat() / artistWords.size
        val artistOk = artistHit >= ARTIST
        val wholeTitle = titleHit >= 1f && titleWords.size >= MIN_TITLE_ALONE
        val enough = when {
            titleHit >= TITLE && artistOk -> true
            !sameLength -> false
            titleHit >= TITLE_SAME_LENGTH && artistOk -> true
            else -> !fileHasArtist && wholeTitle
        }
        // El que dura lo mismo gana a igualdad de palabras.
        return if (enough) titleHit + artistHit + (if (sameLength) LENGTH_BONUS else 0f) else null
    }

    /** "Artista - Canción" o "Canción by Artista": el nombre del archivo sí dice un artista. */
    private val SPLIT = Regex("\\s[-–—]\\s|\\sby\\s", RegexOption.IGNORE_CASE)
    private const val TITLE = 0.75f
    private const val TITLE_SAME_LENGTH = 0.6f
    private const val ARTIST = 0.5f
    private const val MIN_TITLE_ALONE = 2
    private const val SAME_LENGTH_MS = 3_000L
    private const val LENGTH_BONUS = 0.5f
}
