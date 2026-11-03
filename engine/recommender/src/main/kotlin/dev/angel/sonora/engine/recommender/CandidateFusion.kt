package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.Track

/** Resultado de una consulta (un artista, "a continuación" de una canción, un género) y cuánto se confía en ella. */
internal class SeedList(val reason: RecommendationReason, val weight: Float, val tracks: List<Track>)

/**
 * Reciprocal Rank Fusion: cada lista aporta peso / (k + puesto) a sus canciones. Lo que aparece en varias listas
 * sube (lo sugieren varias de tus canciones y artistas a la vez), y una misma canción en dos catálogos cuenta como una.
 * Se queda el motivo de la lista que más aportó.
 */
internal object CandidateFusion {
    private const val RANK_OFFSET = 10f

    private class Entry(val track: Track, var score: Float, var best: Float, var reason: RecommendationReason)

    fun fuse(lists: List<SeedList>): List<RemoteCandidate> {
        val entries = LinkedHashMap<String, Entry>()
        lists.filter { it.weight > 0f }.forEach { list ->
            list.tracks.forEachIndexed { rank, track ->
                val contribution = list.weight / (RANK_OFFSET + rank)
                val entry = entries.getOrPut(SongIdentity.key(track)) { Entry(track, 0f, 0f, list.reason) }
                entry.score += contribution
                if (contribution > entry.best) {
                    entry.best = contribution
                    entry.reason = list.reason
                }
            }
        }
        val top = entries.values.maxOfOrNull { it.score }?.takeIf { it > 0f } ?: return emptyList()
        return entries.values.sortedByDescending { it.score }.map { RemoteCandidate(it.track, it.score / top, it.reason) }
    }
}
