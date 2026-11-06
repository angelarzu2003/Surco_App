package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.engine.recommender.TasteModel.Companion.artistKeys

/**
 * "Mixes para ti" al estilo de YouTube Music:
 * - Cada "Mi mix" (un grupo de gusto) mezcla **tus favoritas de ese estilo** con canciones nuevas, intercaladas; antes
 *   eran solo nuevas y no se sentían tuyos.
 * - "Mi Supermix": todos los mixes revueltos (uno de cada uno), para cuando no quieres elegir.
 * - "Replay": lo que más repites.
 */
internal object PersonalMixes {

    /** Mitad tuyas, mitad nuevas: tus favoritas del grupo (por cuántas veces las escuchaste) entre las nuevas. */
    fun withFavorites(mix: Mix, model: TasteModel, config: RecommenderConfig): Mix {
        val artists = mix.items.flatMapTo(HashSet()) { it.track.artist.artistKeys() }
        val newIds = mix.items.mapTo(HashSet()) { it.track.id }
        val favorites = favoritesOf(model) { track -> track.artist.artistKeys().any { it in artists } }
            .filterNot { it.id in newIds }
            .take(config.mixSize / 2)
            .map { Recommendation(it, RecommendationReason.TasteCluster(mix.label), score = 1f) }
        if (favorites.isEmpty()) return mix
        val fresh = mix.items.take(config.mixSize - favorites.size)
        return mix.copy(items = alternate(favorites, fresh))
    }

    /** Uno de cada mix por turnos, sin repetir canción. */
    fun supermix(mixes: List<Mix>, config: RecommenderConfig): Mix? {
        if (mixes.size < 2) return null
        val seen = HashSet<TrackId>()
        val items = buildList {
            val longest = mixes.maxOf { it.items.size }
            for (i in 0 until longest) {
                mixes.forEach { mix -> mix.items.getOrNull(i)?.takeIf { seen.add(it.track.id) }?.let(::add) }
            }
        }.take(config.mixSize * SUPERMIX_FACTOR)
        return items.takeIf { it.size >= MIN_ITEMS }?.let { Mix(SUPERMIX, MixKind.SUPERMIX, "", it) }
    }

    /** Lo que más repites (al menos dos veces), de más a menos. */
    fun replay(model: TasteModel, config: RecommenderConfig): Mix? {
        val items = favoritesOf(model) { (model.playCounts[it.id] ?: 0) >= MIN_REPEATS }
            .take(config.mixSize)
            .map { Recommendation(it, RecommendationReason.Popular, score = 1f) }
        return items.takeIf { it.size >= MIN_ITEMS }?.let { Mix(REPLAY, MixKind.REPLAY, "", it) }
    }

    /** Tus canciones más escuchadas que cumplen [filter], sin las que rechazaste. */
    private fun favoritesOf(model: TasteModel, filter: (Track) -> Boolean): List<Track> = model.playCounts.entries
        .sortedByDescending { it.value }
        .mapNotNull { (id, _) -> model.tracks[id] }
        .filter { it.id !in model.disliked && filter(it) }

    /** Una y una; lo que sobra de la más larga, al final. */
    fun <T> alternate(a: List<T>, b: List<T>): List<T> = buildList {
        for (i in 0 until maxOf(a.size, b.size)) {
            a.getOrNull(i)?.let(::add)
            b.getOrNull(i)?.let(::add)
        }
    }

    const val SUPERMIX = "supermix"
    const val REPLAY = "replay"
    private const val SUPERMIX_FACTOR = 2
    private const val MIN_ITEMS = 5
    private const val MIN_REPEATS = 2
}
