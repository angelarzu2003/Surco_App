package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RankWeights
import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.engine.recommender.TasteModel.Companion.key
import kotlin.math.ln
import kotlin.math.roundToInt

/** Candidata en línea ya guardada (con id), con su puesto en la fuente y el motivo por el que se buscó. */
internal data class RemoteCandidate(val track: Track, val rank: Int, val total: Int, val reason: RecommendationReason)

/**
 * score = w_largo · sim_largo + w_sesión · sim_sesión + w_pop · popularidad + w_nov · novedad − penalizaciones
 * (sección "Ranking" del plan), y el armado de cada lista con MMR para que no salgan canciones casi iguales.
 */
internal class MixBuilder(private val model: TasteModel, private val weights: RankWeights, private val config: RecommenderConfig) {

    private val space = model.space

    /** Por posición del índice: similitud con el grupo de gusto más cercano y cuál es. */
    private val longTerm: Pair<FloatArray, IntArray>? by lazy {
        if (space == null || model.clusters.isEmpty()) return@lazy null
        val best = FloatArray(space.size) { -1f }
        val which = IntArray(space.size)
        model.clusters.forEachIndexed { c, cluster ->
            space.scores(cluster.centroid).forEachIndexed { i, s ->
                if (s > best[i]) {
                    best[i] = s
                    which[i] = c
                }
            }
        }
        best to which
    }

    private val sessionScores: FloatArray? by lazy { model.session?.let { space?.scores(it) } }

    private val maxPlays = model.playCounts.values.maxOrNull() ?: 0

    fun popularity(id: TrackId): Float = if (maxPlays == 0) 0f else (ln(1.0 + (model.playCounts[id] ?: 0)) / ln(1.0 + maxPlays)).toFloat()

    /** 1 si nunca sonó; se recupera con la misma vida media que las señales. */
    fun novelty(id: TrackId): Float = model.lastPlayed[id]?.let { 1f - Signals.decay(model.nowMs - it, config.signalHalfLife) } ?: 1f

    fun penalty(id: TrackId): Float {
        val last = model.lastPlayed[id] ?: return 0f
        return if (model.nowMs - last < config.recentPenaltyWindow.inWholeMilliseconds) config.recentPenalty else 0f
    }

    private fun combine(simLong: Float, simSession: Float, popularity: Float, novelty: Float, penalty: Float) =
        weights.longTerm * simLong + weights.session * simSession + weights.popularity * popularity + weights.novelty * novelty - penalty

    /** Todas las canciones del teléfono con su puntaje (sin las marcadas "No me gusta"). */
    fun scoreLibrary(): List<Recommendation> = model.candidates.filterNot { it.id in model.disliked }.map { track ->
        val position = model.position(track.id)
        val long = longTerm
        val metadata = model.metadataSimilarity(track)
        val simLong = if (position != null && long != null) long.first[position] else metadata
        val simSession = position?.let { sessionScores?.get(it) } ?: simLong
        val score = combine(simLong, simSession, popularity(track.id), novelty(track.id), penalty(track.id))
        Recommendation(track, localReason(track, position, simLong, simSession), score)
    }

    private fun localReason(track: Track, position: Int?, simLong: Float, simSession: Float): RecommendationReason {
        val long = longTerm
        if (position != null && long != null) {
            return if (sessionScores != null && simSession > simLong) {
                if (model.sessionFromTimeOfDay) RecommendationReason.TimeOfDay else RecommendationReason.Session
            } else {
                RecommendationReason.TasteCluster(model.clusters[long.second[position]].label)
            }
        }
        val seed = model.seeds.firstOrNull { it.kind == TasteSeed.Kind.ARTIST && it.value.key() == track.artist.key() }
        return when {
            seed != null -> RecommendationReason.Seed(seed.value)
            model.artistAffinity(track.artist) > 0f -> RecommendationReason.Artist(track.artist)
            else -> RecommendationReason.Popular
        }
    }

    fun scoreRemote(candidate: RemoteCandidate): Recommendation {
        val track = candidate.track
        // Un artista parecido hereda parte de la afinidad del tuyo con el que se relaciona.
        val related =
            (candidate.reason as? RecommendationReason.RelatedArtist)?.let { RELATED_SHARE * model.artistAffinity(it.relatedTo) } ?: 0f
        val sim = maxOf(model.metadataSimilarity(track), related).coerceAtLeast(0f)
        val popularity = 1f - candidate.rank.toFloat() / candidate.total.coerceAtLeast(1)
        val score = combine(sim, sim, popularity, novelty(track.id), penalty(track.id))
        return Recommendation(track, candidate.reason, score)
    }

    /**
     * Elige [count] de [candidates]: las analizadas pasan por MMR (relevancia vs. parecido con lo ya elegido); las
     * demás entran por puntaje en la misma proporción en que estarían en el top.
     */
    fun diversify(candidates: List<Recommendation>, count: Int, lambda: Float = config.mmrLambda): List<Recommendation> {
        val sorted = candidates.distinctBy { it.track.id }.sortedByDescending { it.score }
        val top = sorted.take(count)
        val vectorCount = top.count { model.position(it.track.id) != null }
        val withVectors = sorted.filter { model.position(it.track.id) != null }.take(count * POOL_FACTOR)
        val picked = if (space != null && withVectors.isNotEmpty() && vectorCount > 0) {
            val order = space.mmr(
                withVectors.map { model.position(it.track.id)!! }.toIntArray(),
                withVectors.map { it.score }.toFloatArray(),
                lambda,
                vectorCount,
            )
            order.map { withVectors[it] }
        } else {
            emptyList()
        }
        val others = sorted.filter { model.position(it.track.id) == null }.take(count - picked.size)
        return (picked + others).sortedByDescending { it.score }
    }

    /** "Para ti": biblioteca (con MMR), afines en línea y un 10 % de exploración. */
    fun forYou(remote: List<RemoteCandidate>, exploration: List<RemoteCandidate>): Mix? {
        val size = config.mixSize
        val exploreCount = if (exploration.isEmpty()) 0 else (size * config.explorationRate).roundToInt().coerceAtLeast(1)
        val remoteCount = if (remote.isEmpty()) 0 else (size * REMOTE_SHARE).roundToInt()
        val local = diversify(scoreLibrary(), size - exploreCount - minOf(remoteCount, remote.size))
        val online = diversify(remote.map(::scoreRemote), size - local.size - exploreCount)
        val explore = exploration.map(::scoreRemote).sortedByDescending { it.score }.distinctBy { it.track.artist.key() }.take(exploreCount)
        val items = interleave(local, online + explore)
        return items.takeIf { it.isNotEmpty() }?.let { Mix(FOR_YOU, MixKind.FOR_YOU, "", finish(it)) }
    }

    /** Un mix por grupo de gusto, con lo que más se le parece. */
    fun clusterMixes(): List<Mix> {
        if (space == null) return emptyList()
        val playable = model.candidates.filterNot { it.id in model.disliked }.filter { model.position(it.id) != null }
        return model.clusters.take(config.maxClusterMixes).mapIndexedNotNull { c, cluster ->
            val scores = space.scores(cluster.centroid)
            val candidates = playable.map { track ->
                val sim = scores[model.position(track.id)!!]
                Recommendation(
                    track,
                    RecommendationReason.TasteCluster(cluster.label),
                    CLUSTER_SIM * sim + CLUSTER_NOVELTY * novelty(track.id) - penalty(track.id),
                )
            }
            val items = diversify(candidates, config.mixSize)
            items.takeIf { it.size >= MIN_MIX }?.let { Mix("cluster-$c", MixKind.CLUSTER, cluster.label, finish(it)) }
        }
    }

    /** "Similar a…": la canción que más te gustó hace poco (o la última que escuchaste completa) como semilla. */
    fun similarTo(): Mix? {
        if (space == null) return null
        val seedId = (model.recentLikes + model.lastPlayed.entries.sortedByDescending { it.value }.map { it.key })
            .firstOrNull { model.position(it) != null } ?: return null
        val seed = model.tracks[seedId] ?: return null
        val items = similarToSeed(seed, emptyList())
        return items.takeIf { it.size >= MIN_MIX }?.let { Mix("similar-${seed.id.value}", MixKind.SIMILAR_TO, seed.title, it) }
    }

    private fun similarToSeed(seed: Track, remote: List<RemoteCandidate>): List<Recommendation> {
        val reason = RecommendationReason.SimilarTo(seed.title, seed.artist)
        val position = model.position(seed.id)
        val scores = position?.let { space?.scores(space.vector(it)) }
        val local = model.candidates.filter { it.id != seed.id && it.id !in model.disliked }.map { track ->
            val sim = model.position(track.id)?.let { scores?.get(it) } ?: (model.metadataSimilarityTo(seed, track))
            Recommendation(track, reason, SEED_SIM * sim + SEED_NOVELTY * novelty(track.id) - penalty(track.id))
        }
        val online = remote.map { scoreRemote(it).copy(reason = reason) }
        return finish(diversify(local + online, config.mixSize, RADIO_LAMBDA))
    }

    fun radio(seed: Track, remote: List<RemoteCandidate>): Mix {
        val items = similarToSeed(seed, remote)
        val first = Recommendation(seed, RecommendationReason.SimilarTo(seed.title, seed.artist), 1f)
        val features = model.features.mapKeys { it.key.value }
        val ordered = Ordering.smoothTransitions(first, items, features, ::similarity, config.bpmTolerance)
        return Mix("radio-${seed.id.value}", MixKind.RADIO, seed.title, ordered)
    }

    private fun similarity(a: Long, b: Long): Float {
        val pa = model.position(TrackId(a)) ?: return 0f
        val pb = model.position(TrackId(b)) ?: return 0f
        val va = space?.vector(pa) ?: return 0f
        val vb = space.vector(pb)
        return va.indices.sumOf { (va[it] * vb[it]).toDouble() }.toFloat()
    }

    fun mood(mood: Mood, remote: List<RemoteCandidate>): Mix {
        val local = scoreLibrary().filter { rec -> model.features[rec.track.id]?.let(mood::matches) == true }
        val online = remote.map(::scoreRemote)
        val items = finish(diversify(local + online, config.mixSize))
        return Mix("mood-${mood.name}", MixKind.MOOD, mood.name, items)
    }

    /** "Descubrimientos": en línea lo que no has oído; sin red, lo de tu biblioteca que nunca sonó. */
    fun discoveries(remote: List<RemoteCandidate>): Mix? {
        val pool = remote.filter { model.lastPlayed[it.track.id] == null }.map(::scoreRemote).ifEmpty {
            scoreLibrary().filter { model.lastPlayed[it.track.id] == null }
                .map { it.copy(reason = RecommendationReason.Discovery(it.track.genre)) }
        }
        val items = finish(diversify(pool, config.mixSize))
        return items.takeIf { it.size >= MIN_MIX }?.let { Mix(DISCOVERIES, MixKind.DISCOVERIES, "", it) }
    }

    private fun finish(items: List<Recommendation>) = Ordering.limitArtistRuns(items, config.maxSameArtistInARow)

    /** Reparte [extra] entre [base] a intervalos regulares (no todo al final). */
    private fun interleave(base: List<Recommendation>, extra: List<Recommendation>): List<Recommendation> {
        if (extra.isEmpty()) return base
        val every = ((base.size + extra.size) / extra.size).coerceAtLeast(2)
        val result = ArrayList<Recommendation>(base.size + extra.size)
        val pending = extra.toMutableList()
        base.forEachIndexed { i, rec ->
            result += rec
            if ((i + 1) % (every - 1) == 0 && pending.isNotEmpty()) result += pending.removeAt(0)
        }
        result += pending
        return result
    }

    private fun TasteModel.metadataSimilarityTo(seed: Track, track: Track): Float {
        val sameArtist = seed.artist.isNotBlank() && seed.artist.key() == track.artist.key()
        val sameGenre = Genres.classify(seed.genre)?.let { it == Genres.classify(track.genre) } == true
        return (if (sameArtist) SAME_ARTIST else 0f) + (if (sameGenre) SAME_GENRE else 0f) + METADATA_SHARE * metadataSimilarity(track)
    }

    companion object {
        const val FOR_YOU = "for-you"
        const val DISCOVERIES = "discoveries"
        private const val POOL_FACTOR = 3
        private const val RELATED_SHARE = 0.7f
        private const val REMOTE_SHARE = 0.2f
        private const val MIN_MIX = 5
        private const val CLUSTER_SIM = 0.85f
        private const val CLUSTER_NOVELTY = 0.15f
        private const val SEED_SIM = 0.85f
        private const val SEED_NOVELTY = 0.15f
        private const val RADIO_LAMBDA = 0.6f
        private const val SAME_ARTIST = 0.5f
        private const val SAME_GENRE = 0.3f
        private const val METADATA_SHARE = 0.2f
    }
}
