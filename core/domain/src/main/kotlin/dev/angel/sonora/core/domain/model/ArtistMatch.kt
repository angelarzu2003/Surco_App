package dev.angel.sonora.core.domain.model

/** Si una canción es de un artista, aunque venga con invitados o con el nombre del canal ("Sia, Diplo", "Sia - Topic"). */
object ArtistMatch {
    /** Entre artistas de una misma canción. Sin "y" ni "and": son parte de muchos nombres. */
    private val SEPARATORS = Regex("[,;&/]|\\b(?:feat|ft|featuring|x)\\b\\.?", RegexOption.IGNORE_CASE)

    /** Compara el nombre completo: "Sia" es "Sia" y "Sia, Diplo", pero no "Anastasia". */
    fun isBy(wanted: String, artist: String): Boolean {
        val key = ArtistNames.key(wanted)
        if (key.isEmpty()) return wanted.isNotBlank() && wanted.trim().equals(artist.trim(), ignoreCase = true)
        return ArtistNames.key(artist) == key || artist.split(SEPARATORS).any { ArtistNames.key(it) == key }
    }
}
