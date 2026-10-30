package dev.angel.sonora.core.domain.model

import java.text.Normalizer
import kotlin.math.abs

/**
 * Canciones repetidas en el teléfono: mismo título y artista (sin acentos, mayúsculas ni adornos de puntuación) y casi
 * la misma duración. En cada grupo la primera es la que conviene conservar (sin pérdida, más bits, más kbps, más
 * pesada); las demás son copias.
 */
object Duplicates {

    fun find(tracks: List<Track>): List<List<Track>> = tracks
        .filter { !it.isRemote && it.title.isNotBlank() }
        .groupBy { key(it.title, it.artist) }
        .values
        .flatMap(::splitByDuration)
        .filter { it.size > 1 }
        .map { group -> group.sortedWith(BEST_FIRST) }
        .sortedBy { it.first().title.lowercase() }

    /** Dentro del mismo nombre, solo son la misma canción si duran casi lo mismo (una versión en vivo no es copia). */
    private fun splitByDuration(sameName: List<Track>): List<List<Track>> {
        val groups = mutableListOf<MutableList<Track>>()
        sameName.sortedBy { it.durationMs }.forEach { track ->
            val same = groups.lastOrNull()?.takeIf { abs(it.first().durationMs - track.durationMs) <= DURATION_TOLERANCE_MS }
            if (same != null) same += track else groups += mutableListOf(track)
        }
        return groups
    }

    private fun key(title: String, artist: String): String = Normalizer.normalize("$title|$artist", Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .lowercase()
        .replace(NOT_ALPHANUMERIC, "")

    private val BEST_FIRST: Comparator<Track> = compareByDescending<Track> { it.quality == QualityLevel.HI_RES }
        .thenByDescending { it.quality == QualityLevel.LOSSLESS }
        .thenByDescending { it.bitDepth ?: 0 }
        .thenByDescending { it.bitrateKbps ?: 0 }
        .thenByDescending { it.sizeBytes ?: 0 }

    private const val DURATION_TOLERANCE_MS = 2_000L
    private val DIACRITICS = Regex("\\p{Mn}+")
    private val NOT_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}|]+")
}
