package dev.angel.sonora.core.domain.model

import java.text.Normalizer

/** Nombres de artista como los escribe YouTube ("OllyMursVEVO", "Bad Bunny - Topic", "Olly Murs ft. Flo Rida"). */
internal object ArtistNames {
    private val MARKS = Regex("\\p{Mn}+")
    private val FEATURING = Regex("\\s*\\(?\\b(feat|ft|featuring)\\b\\.?.*$", RegexOption.IGNORE_CASE)
    private val CHANNEL_SUFFIX = Regex("(\\s*-\\s*topic|\\s*-\\s*tema|vevo|\\s*official|\\s*oficial)$", RegexOption.IGNORE_CASE)
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    /** El artista principal, sin invitados ni el sufijo del canal. */
    private fun main(artist: String): String = CHANNEL_SUFFIX.replace(FEATURING.replace(artist.trim(), ""), "").trim()

    /** Clave para comparar: sin mayúsculas, acentos, espacios ni signos ("ollymurs"). */
    fun key(artist: String): String =
        NOT_WORD.replace(MARKS.replace(Normalizer.normalize(main(artist).lowercase(), Normalizer.Form.NFD), ""), "")
}
