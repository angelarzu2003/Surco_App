package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.RemoteTrack
import java.text.Normalizer
import kotlin.math.abs

/**
 * Decide si dos resultados son la misma canción (Plan D y "Buscar mejor versión"): título y artista
 * equivalentes sin acentos, mayúsculas ni adornos ("(Official Video)", "feat. …"), y duración parecida.
 */
object TrackMatcher {
    private val DECORATIONS = Regex(
        "\\s*[(\\[][^)\\]]*(official|oficial|video|audio|lyric|letra|remaster|hd|4k|visualizer)[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE,
    )
    private val FEATURING = Regex("\\s+(feat\\.?|ft\\.?|featuring|con)\\s+.*$", RegexOption.IGNORE_CASE)
    private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
    private val DIACRITICS = Regex("\\p{Mn}+")

    fun sameSong(reference: RemoteTrack, title: String, artist: String, durationMs: Long, toleranceMs: Long): Boolean {
        val durationOk = reference.durationMs <= 0 || durationMs <= 0 || abs(reference.durationMs - durationMs) <= toleranceMs
        return durationOk && sameText(reference.title, title) && sameArtist(reference.artist, artist)
    }

    fun normalize(text: String): String {
        val plain = Normalizer.normalize(text.replace(DECORATIONS, "").replace(FEATURING, ""), Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .lowercase()
        return plain.replace(NON_ALPHANUMERIC, " ").trim()
    }

    private fun sameText(a: String, b: String): Boolean {
        val x = normalize(a)
        val y = normalize(b)
        return x.isNotEmpty() && y.isNotEmpty() && (x == y || x.startsWith(y) || y.startsWith(x))
    }

    /** El artista puede venir vacío o con más nombres ("Daft Punk, Pharrell"); basta con que uno contenga al otro. */
    private fun sameArtist(a: String, b: String): Boolean {
        val x = normalize(a)
        val y = normalize(b)
        return x.isEmpty() || y.isEmpty() || x.contains(y) || y.contains(x)
    }
}
