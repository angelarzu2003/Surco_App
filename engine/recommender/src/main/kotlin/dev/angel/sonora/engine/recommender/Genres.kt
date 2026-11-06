package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Mood

/** Lleva los géneros libres de las etiquetas ("Hip-Hop/Rap", "lofi beats") a los de Explorar, y sus vecinos. */
internal object Genres {
    private val KEYWORDS: List<Pair<ExploreGenre, List<String>>> = listOf(
        ExploreGenre.LOFI to listOf("lo-fi", "lofi", "lo fi"),
        ExploreGenre.HIP_HOP to listOf("hip", "rap", "trap"),
        ExploreGenre.RNB to listOf("r&b", "rnb", "soul", "funk"),
        // También los nombres que dan iTunes y Last.fm para la música en español ("Música Mexicana", "Urbano latino").
        ExploreGenre.LATIN to listOf(
            "latin", "reggaeton", "salsa", "cumbia", "bachata", "bolero", "regional", "urbano", "mexican", "corrido",
            "norteñ", "norten", "ranchera", "grupero", "mariachi", "tropical", "merengue", "sierreñ", "vallenato",
        ),
        ExploreGenre.ELECTRONIC to listOf("electr", "house", "techno", "edm", "dubstep", "trance", "drum", "dance", "synth"),
        ExploreGenre.ROCK to listOf("rock", "metal", "punk", "indie", "alternative", "grunge"),
        ExploreGenre.JAZZ to listOf("jazz", "blues", "swing"),
        ExploreGenre.CLASSICAL to listOf("classical", "clásica", "clasica", "orchestra", "piano", "baroque"),
        ExploreGenre.AMBIENT to listOf("ambient", "drone", "new age"),
        ExploreGenre.CHILL to listOf("chill", "downtempo"),
        ExploreGenre.WORKOUT to listOf("workout", "energetic", "gym"),
        ExploreGenre.POP to listOf("pop"),
    )

    /** Géneros cercanos: a dónde explorar sin que suene a otro planeta. */
    private val NEIGHBORS: Map<ExploreGenre, List<ExploreGenre>> = mapOf(
        ExploreGenre.LOFI to listOf(ExploreGenre.CHILL, ExploreGenre.JAZZ, ExploreGenre.HIP_HOP),
        ExploreGenre.CHILL to listOf(ExploreGenre.LOFI, ExploreGenre.AMBIENT, ExploreGenre.RNB),
        ExploreGenre.AMBIENT to listOf(ExploreGenre.CHILL, ExploreGenre.CLASSICAL, ExploreGenre.ELECTRONIC),
        ExploreGenre.JAZZ to listOf(ExploreGenre.LOFI, ExploreGenre.RNB, ExploreGenre.CLASSICAL),
        ExploreGenre.CLASSICAL to listOf(ExploreGenre.AMBIENT, ExploreGenre.JAZZ),
        ExploreGenre.ELECTRONIC to listOf(ExploreGenre.WORKOUT, ExploreGenre.POP, ExploreGenre.AMBIENT),
        ExploreGenre.WORKOUT to listOf(ExploreGenre.ELECTRONIC, ExploreGenre.HIP_HOP),
        ExploreGenre.HIP_HOP to listOf(ExploreGenre.RNB, ExploreGenre.LOFI, ExploreGenre.LATIN),
        ExploreGenre.RNB to listOf(ExploreGenre.HIP_HOP, ExploreGenre.POP, ExploreGenre.JAZZ),
        ExploreGenre.POP to listOf(ExploreGenre.ROCK, ExploreGenre.RNB, ExploreGenre.LATIN, ExploreGenre.ELECTRONIC),
        ExploreGenre.ROCK to listOf(ExploreGenre.POP, ExploreGenre.ELECTRONIC),
        ExploreGenre.LATIN to listOf(ExploreGenre.POP, ExploreGenre.HIP_HOP),
    )

    fun classify(genre: String?): ExploreGenre? {
        val text = genre?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        ExploreGenre.entries.firstOrNull { it.name.equals(text, ignoreCase = true) }?.let { return it }
        return KEYWORDS.firstOrNull { (_, words) -> words.any { it in text } }?.first
    }

    fun neighbors(genre: ExploreGenre): List<ExploreGenre> = NEIGHBORS[genre].orEmpty()

    /** Cómo buscar el género en un catálogo sin tendencias por género (YouTube). */
    fun searchQuery(genre: ExploreGenre): String = when (genre) {
        ExploreGenre.ELECTRONIC -> "electronic hits"
        ExploreGenre.HIP_HOP -> "hip hop hits"
        ExploreGenre.LOFI -> "lofi beats"
        ExploreGenre.POP -> "pop hits"
        ExploreGenre.ROCK -> "rock hits"
        ExploreGenre.JAZZ -> "jazz classics"
        ExploreGenre.CLASSICAL -> "classical masterpieces"
        ExploreGenre.AMBIENT -> "ambient music"
        ExploreGenre.LATIN -> "musica latina exitos"
        ExploreGenre.RNB -> "r&b soul hits"
        ExploreGenre.CHILL -> "chill vibes"
        ExploreGenre.WORKOUT -> "workout music"
    }

    /**
     * Géneros en línea que acompañan un estado de ánimo cuando la biblioteca no alcanza, en orden de preferencia
     * (el segundo tiene equivalente en Audius por si Jamendo no está configurado).
     */
    fun forMood(mood: Mood): List<ExploreGenre> = when (mood) {
        Mood.ENERGY -> listOf(ExploreGenre.WORKOUT, ExploreGenre.ELECTRONIC)
        Mood.CHILL -> listOf(ExploreGenre.CHILL, ExploreGenre.AMBIENT)
        Mood.FOCUS -> listOf(ExploreGenre.LOFI)
        Mood.PARTY -> listOf(ExploreGenre.ELECTRONIC, ExploreGenre.LATIN)
    }
}
