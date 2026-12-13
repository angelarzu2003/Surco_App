package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RankWeights
import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.engine.recommender.TasteModel.Companion.artistKeys
import dev.angel.sonora.engine.recommender.TasteModel.Companion.key
import dev.angel.sonora.engine.recommender.ia.IaAudioFit
import dev.angel.sonora.engine.recommender.ia.IaScores
import kotlin.math.ln
import kotlin.math.roundToInt

/** Candidata en línea ya guardada (con id). [evidence] (0–1): cuántas de tus consultas la sugieren y qué tan arriba. */
internal data class RemoteCandidate(val track: Track, val evidence: Float, val reason: RecommendationReason)

/**
 * score = w_largo · sim_largo + w_sesión · sim_sesión + w_pop · evidencia + w_nov · novedad − penalizaciones
 * (sección "Ranking" del plan), y el armado de cada lista con MMR para que no salgan canciones casi iguales.
 *
 * [externalOnly]: solo música en línea que no tengas ya en el teléfono; es lo normal con red. Lo del teléfono solo se
 * usa cuando no hay de otra (sin conexión o sin respuesta de los catálogos).
 */
internal class MixBuilder(
    val model: TasteModel,
    private val weights: RankWeights,
    private val config: RecommenderConfig,
    private val externalOnly: Boolean = false,
    /** Puntajes de la IA de esta tanda; null = el algoritmo de siempre (ADR 0035). */
    private val ia: IaScores? = null,
) {

    private val space = model.space

    private val candidates: List<Track> =
        if (externalOnly) model.candidates.filter { it.isRemote && !model.phone.contains(it) } else model.candidates

    private val servedAt: Map<TrackId, Long> = model.served.associate { it.trackId to it.servedAtMs }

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

    /** Lo de siempre, la IA si ordenó esta tanda y lo que saltas o terminas en esta sesión (mejora C). */
    private fun combine(track: Track, simLong: Float, simSession: Float, popularity: Float, novelty: Float, penalty: Float) =
        weights.longTerm * simLong + weights.session * simSession + weights.popularity * popularity + weights.novelty * novelty +
            (ia?.let { weights.ia * it.of(track.id) } ?: 0f) + model.sessionReaction.adjust(track.artist) - penalty

    /**
     * "Por qué te la recomiendo" (mejora 5.1): si la IA encontró en tu historial una canción que se le parece, ese es el
     * motivo, salvo que ya traiga uno más específico (tu artista, una semilla, la radio, un artista parecido…).
     */
    private fun explained(id: TrackId, reason: RecommendationReason): RecommendationReason {
        val like = ia?.similarTo?.get(id) ?: return reason
        val generic = reason is RecommendationReason.Popular || reason is RecommendationReason.Discovery ||
            reason is RecommendationReason.Session || reason is RecommendationReason.TimeOfDay
        return if (generic) RecommendationReason.SimilarTo(like.title, like.artist) else reason
    }

    /** Se recomendó hace poco y no la tocaste: que le toque a otra (así Inicio no repite lo mismo). */
    private fun fatigue(id: TrackId): Float {
        val served = servedAt[id] ?: return 0f
        val ignored = (model.lastPlayed[id] ?: 0L) < served
        val recent = model.nowMs - served < config.servedFatigueWindow.inWholeMilliseconds
        return if (ignored && recent) config.servedFatiguePenalty else 0f
    }

    /** Lo ya analizado con su puntaje (sin las marcadas "No me gusta"). */
    fun scoreLibrary(): List<Recommendation> = candidates.filterNot { it.id in model.disliked }.map { track ->
        val position = model.position(track.id)
        val long = longTerm
        val metadata = model.metadataSimilarity(track)
        val simLong = if (position != null && long != null) long.first[position] else metadata
        val simSession = position?.let { sessionScores?.get(it) } ?: simLong
        val score = combine(track, simLong, simSession, popularity(track.id), novelty(track.id), penalty(track.id))
        Recommendation(track, explained(track.id, localReason(track, position, simLong, simSession)), score)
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
        val reason = candidate.reason
        // Un artista parecido hereda parte de la afinidad del tuyo con el que se relaciona.
        val related = (reason as? RecommendationReason.RelatedArtist)?.let { RELATED_SHARE * model.artistAffinity(it.relatedTo) } ?: 0f
        // La plataforma la sugiere después de una canción tuya: se parece aunque el artista te sea nuevo.
        val following = if (reason is RecommendationReason.SimilarTo) SIMILAR_FLOOR else 0f
        // Si ya sonó y se analizó, su sonido dice más que su artista.
        val position = model.position(track.id)
        val sounds = position?.let { p -> longTerm?.first?.get(p) } ?: 0f
        val sim = maxOf(model.metadataSimilarity(track), related, following, sounds).coerceAtLeast(0f)
        val session = maxOf(sim, sessionAffinity(track, reason), position?.let { sessionScores?.get(it) } ?: 0f)
        val score = combine(track, sim, session, candidate.evidence, novelty(track.id), penalty(track.id) + fatigue(track.id))
        return Recommendation(track, explained(track.id, reason), score)
    }

    /** Sin análisis no hay vector de sesión: basta con que sea de un artista (o pariente) de lo que oyes ahora. */
    private fun sessionAffinity(track: Track, reason: RecommendationReason): Float {
        val artists = model.sessionArtists
        return when {
            artists.isEmpty() -> 0f
            track.artist.artistKeys().any { it in artists } -> SESSION_ARTIST
            reason is RecommendationReason.RelatedArtist && reason.relatedTo.artistKeys().any { it in artists } -> SESSION_RELATED
            reason is RecommendationReason.SimilarTo && reason.artist.artistKeys().any { it in artists } -> SESSION_ARTIST
            else -> 0f
        }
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
        val others = limitPerArtist(sorted.filter { model.position(it.track.id) == null }, count - picked.size, picked)
        return (picked + others).sortedByDescending { it.score }
    }

    /**
     * Sin vectores no hay MMR: la variedad la da el tope por artista ([RecommenderConfig.maxPerArtist]). Si no alcanza
     * para llenar la lista, entran las que se quedaron fuera (mejor repetir artista que dejarla corta).
     */
    private fun limitPerArtist(sorted: List<Recommendation>, count: Int, already: List<Recommendation>): List<Recommendation> {
        if (count <= 0) return emptyList()
        val perArtist = already.groupingBy { it.track.artist.key() }.eachCount().toMutableMap()
        val (fits, rest) = sorted.partition { rec ->
            val artist = rec.track.artist.key()
            val used = perArtist[artist] ?: 0
            (used < config.maxPerArtist).also { fits -> if (fits) perArtist[artist] = used + 1 }
        }
        return (fits + rest).take(count)
    }

    /** "Para ti": música en línea nueva para ti y un poco de exploración; sin red, lo del teléfono. */
    fun forYou(remote: List<RemoteCandidate>, exploration: List<RemoteCandidate>): Mix? {
        val size = config.mixSize
        val exploreCount = if (exploration.isEmpty()) 0 else (size * config.explorationRate).roundToInt().coerceAtLeast(1)
        if (externalOnly) {
            val heard = diversify(scoreLibrary().filterNot { heardLately(it.track) }, (size * config.reheardShare).roundToInt())
            val heardIds = heard.mapTo(HashSet()) { it.track.id }
            val fresh = remote.filterNot { it.track.id in heardIds || heardLately(it.track) }.map(::scoreRemote)
            val online = knownAndNew(fresh, size - exploreCount - heard.size)
            val chosen = heardIds + online.map { it.track.id }
            val explore = exploration.filterNot { it.track.id in chosen }.map(::scoreRemote)
                .sortedByDescending { it.score }.distinctBy { it.track.artist.key() }.take(exploreCount)
            val items = interleave((online + heard).sortedByDescending { it.score }, explore)
            return items.takeIf { it.isNotEmpty() }?.let { Mix(FOR_YOU, MixKind.FOR_YOU, "", finish(it)) }
        }
        val remoteCount = if (remote.isEmpty()) 0 else (size * REMOTE_SHARE).roundToInt()
        val local = diversify(scoreLibrary(), size - exploreCount - minOf(remoteCount, remote.size))
        val online = diversify(remote.map(::scoreRemote), size - local.size - exploreCount)
        val explore = exploration.map(::scoreRemote).sortedByDescending { it.score }.distinctBy { it.track.artist.key() }.take(exploreCount)
        val items = interleave(local, online + explore)
        return items.takeIf { it.isNotEmpty() }?.let { Mix(FOR_YOU, MixKind.FOR_YOU, "", finish(it)) }
    }

    /**
     * Lo que sonó hace menos de [RECENT_REPEAT_DAYS] días no vuelve a Selecciones rápidas (cada vez que entras hay algo
     * distinto), salvo lo que te gusta.
     */
    private fun heardLately(track: Track): Boolean {
        if (track.liked) return false
        val last = model.lastPlayed[track.id] ?: return false
        return model.nowMs - last < RECENT_REPEAT_DAYS * DAY_MS
    }

    /**
     * Dos tercios de artistas que ya escuchas (canciones suyas nuevas para ti) y un tercio de artistas parecidos o nuevos;
     * si de unos no alcanza, se completa con los otros. Con la exploración (10 %) queda ~60/30/10.
     */
    private fun knownAndNew(candidates: List<Recommendation>, count: Int): List<Recommendation> {
        val (known, others) = candidates.partition { model.artistAffinity(it.track.artist) > 0f }
        val knownCount = (count * KNOWN_SHARE).roundToInt()
        val fromKnown = roundRobinByArtist(known, knownCount)
        val fromOthers = diversify(others, count - fromKnown.size)
        val missing = count - fromKnown.size - fromOthers.size
        val extra = if (missing > 0) {
            diversify(known.filterNot { rec -> fromKnown.any { it.track.id == rec.track.id } }, missing)
        } else {
            emptyList()
        }
        return (fromKnown + fromOthers + extra).sortedByDescending { it.score }
    }

    /**
     * La mejor de cada uno de tus artistas, luego la segunda de cada uno…: con pocos lugares no se los lleva todos el
     * artista con más canciones (o con la que mejor puntúa).
     */
    private fun roundRobinByArtist(candidates: List<Recommendation>, count: Int): List<Recommendation> {
        val queues = candidates.distinctBy { it.track.id }.sortedByDescending { it.score }
            .groupBy { it.track.artist.key() }.values.map { it.toMutableList() }
        val picked = ArrayList<Recommendation>(count)
        while (picked.size < count && queues.any { it.isNotEmpty() }) {
            queues.forEach { queue -> if (picked.size < count && queue.isNotEmpty()) picked += queue.removeAt(0) }
        }
        return picked
    }

    /** Un mix por grupo de gusto, con lo que más se le parece. */
    fun clusterMixes(): List<Mix> {
        genreMixes().takeIf { it.size >= MIN_GENRE_MIXES }?.let { return it }
        if (space == null) return emptyList()
        val playable = candidates.filterNot { it.id in model.disliked }.filter { model.position(it.id) != null }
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

    /**
     * "Tus mixes" con música en línea: uno por género que escuchas ([genreMixGroups]); con menos de dos géneros, uno por
     * grupo de gusto con canciones de sus artistas y de sus parientes, y sin grupos (poca música analizada), uno por
     * cada uno de tus artistas favoritos. Una canción solo sale en un mix.
     */
    fun externalMixes(remote: List<RemoteCandidate>): List<Mix> {
        val byTaste = model.clusters.take(config.maxClusterMixes).mapIndexedNotNull { c, cluster ->
            model.clusterArtists[c]?.let { artists -> MixGroup("cluster-$c", cluster.label, artists) }
        }.ifEmpty {
            model.topArtists(config.maxClusterMixes).map { MixGroup("artist-${it.key()}", it, listOf(it)) }
        }
        val byGenre = mixesFrom(genreMixGroups(), remote)
        if (byGenre.size >= MIN_GENRE_MIXES) return byGenre
        return mixesFrom(byTaste, remote)
    }

    private fun mixesFrom(groups: List<MixGroup>, remote: List<RemoteCandidate>): List<Mix> {
        val used = HashSet<TrackId>()
        return groups.mapNotNull { group ->
            val names = group.artists.flatMapTo(HashSet()) { it.artistKeys() }
            val pool = remote.filter { it.track.id !in used && belongs(it, names, group.genre) }
                .map { scoreRemote(it).copy(reason = RecommendationReason.TasteCluster(group.label)) }
            val items = diversify(pool, config.mixSize)
            items.takeIf { it.size >= MIN_MIX }?.let { chosen ->
                chosen.mapTo(used) { it.track.id }
                Mix(group.id, MixKind.CLUSTER, group.label, finish(chosen))
            }
        }
    }

    /** Sin red: los mixes por género con lo del teléfono (tus artistas de ese género y lo etiquetado así). */
    private fun genreMixes(): List<Mix> {
        val groups = genreMixGroups()
        if (groups.isEmpty()) return emptyList()
        val playable = candidates.filterNot { it.id in model.disliked }
        val used = HashSet<TrackId>()
        return groups.mapNotNull { group ->
            val names = group.artists.flatMapTo(HashSet()) { it.artistKeys() }
            val pool = playable
                .filter { it.id !in used && (it.artist.artistKeys().any { a -> a in names } || Genres.classify(it.genre) == group.genre) }
                .map { track ->
                    val score = GENRE_TASTE * popularity(track.id) + GENRE_ARTIST * model.artistAffinity(track.artist) +
                        CLUSTER_NOVELTY * novelty(track.id) - penalty(track.id)
                    Recommendation(track, RecommendationReason.TasteCluster(group.label), score)
                }
            diversify(pool, config.mixSize).takeIf { it.size >= MIN_MIX }?.let { chosen ->
                chosen.mapTo(used) { it.track.id }
                Mix(group.id, MixKind.CLUSTER, group.label, finish(chosen))
            }
        }
    }

    /**
     * Un mix por cada género que escuchas (Mi mix 1 rock, Mi mix 2 pop…), con tus artistas de ese género; si quedan
     * lugares, una segunda vuelta con los siguientes artistas de los géneros que tienen de sobra, así salen intercalados
     * (rock, pop, rock, pop) en vez de todos de un mismo género. Vacío si escuchas un solo género (o nada etiquetado).
     */
    private fun genreMixGroups(): List<MixGroup> {
        val genres = model.genreGroups()
        if (genres.size < MIN_GENRE_MIXES) return emptyList()
        return (0 until GENRE_ROUNDS).flatMap { round ->
            genres.mapNotNull { group ->
                group.artists.drop(round * ARTISTS_PER_MIX).take(ARTISTS_PER_MIX)
                    .takeIf { it.isNotEmpty() && (round == 0 || it.size >= MIN_SECOND_ROUND) }
                    ?.let { artists ->
                        val label = artists.take(LABEL_ARTISTS).joinToString(", ")
                        MixGroup("genre-${group.genre.name}-$round", label, artists, group.genre)
                    }
            }
        }.take(config.maxClusterMixes)
    }

    /** De dónde sale un mix: [artists] (nombres como se muestran) y, si es por género, también lo etiquetado [genre]. */
    private data class MixGroup(val id: String, val label: String, val artists: List<String>, val genre: ExploreGenre? = null)

    private fun belongs(candidate: RemoteCandidate, artists: Set<String>, genre: ExploreGenre? = null): Boolean {
        val reason = candidate.reason
        return candidate.track.artist.artistKeys().any { it in artists } ||
            (genre != null && Genres.classify(candidate.track.genre) == genre) ||
            (reason is RecommendationReason.RelatedArtist && reason.relatedTo.artistKeys().any { it in artists }) ||
            (reason is RecommendationReason.SimilarTo && reason.artist.artistKeys().any { it in artists })
    }

    /** "Similar a…" con música en línea; [remote] se buscó a partir de [seed]. */
    fun similarToExternal(seed: Track, remote: List<RemoteCandidate>): Mix? {
        val items = similarToSeed(seed, remote)
        return items.takeIf { it.size >= MIN_MIX }?.let { Mix("similar-${seed.id.value}", MixKind.SIMILAR_TO, seed.title, it) }
    }

    /** Las últimas recomendaciones en línea: Inicio las muestra al abrir mientras responden los catálogos. */
    fun lastServed(): Mix? {
        val items = model.served.mapNotNull { served ->
            model.tracks[served.trackId]
                ?.takeIf { it.isRemote && it.id !in model.disliked && !model.phone.contains(it) }
                ?.let { Recommendation(it, served.reason, 0f) }
        }.distinctBy { it.track.id }.take(config.mixSize)
        return items.takeIf { it.size >= MIN_MIX }?.let { Mix(FOR_YOU, MixKind.FOR_YOU, "", finish(it)) }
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
        val local = candidates.filter { it.id != seed.id && it.id !in model.disliked }.mapNotNull { track ->
            val byVector = model.position(track.id)?.let { scores?.get(it) }
            // Con la radio en línea, lo de tu historial solo entra si es del mismo artista o género. Parecerse "por el
            // sonido" no basta: en la prueba del 28/11 la radio de Tame Impala traía electrónica de tu historial y hasta
            // música de meditación ("Heart Chakra Association"). Sin red, el sonido sigue mandando.
            if (remote.isNotEmpty() && !model.sharesArtistOrGenre(seed, track)) return@mapNotNull null
            val sim = byVector ?: model.metadataSimilarityTo(seed, track)
            Recommendation(track, reason, SEED_SIM * sim + SEED_NOVELTY * novelty(track.id) - penalty(track.id) + sessionAdjust(track))
        }
        // Aquí manda la canción semilla, no tu gusto general: lo que más consultas sugieren después de ella va primero.
        val online = remote.map {
            val score = SEED_SIM * it.evidence + SEED_NOVELTY * novelty(it.track.id) - penalty(it.track.id) + sessionAdjust(it.track)
            Recommendation(it.track, reason, score)
        }
        return finish(diversify(local + online, config.mixSize, RADIO_LAMBDA))
    }

    private fun sessionAdjust(track: Track) = model.sessionReaction.adjust(track.artist)

    fun radio(seed: Track, remote: List<RemoteCandidate>): Mix {
        val items = similarToSeed(seed, remote)
        val first = Recommendation(seed, RecommendationReason.SimilarTo(seed.title, seed.artist), 1f)
        // Lo que el teléfono no analizó pero está en el mapa con datos de AcousticBrainz (mejora B) también se ordena por
        // tempo y tonalidad; el análisis propio siempre gana.
        val catalog = ia?.audio.orEmpty().filterKeys { it !in model.features }.mapValues { (id, audio) -> IaAudioFit.features(id, audio) }
        val features = (catalog + model.features).mapKeys { it.key.value }
        // Las transiciones suaves solo se pueden medir desde una semilla analizada. Sin eso, ordenarlas ponía primero lo
        // ya analizado de tu historial (sin parecido a la semilla) y la canción que seguía "no tenía nada que ver": manda
        // el parecido con la semilla (la radio de YouTube Music va arriba).
        val ordered = if (features.containsKey(seed.id.value)) {
            Ordering.smoothTransitions(first, items, features, ::similarity, config.bpmTolerance)
        } else {
            listOf(first) + items
        }
        return Mix("radio-${seed.id.value}", MixKind.RADIO, seed.title, ordered)
    }

    private fun similarity(a: Long, b: Long): Float {
        val pa = model.position(TrackId(a)) ?: return 0f
        val pb = model.position(TrackId(b)) ?: return 0f
        val va = space?.vector(pa) ?: return 0f
        val vb = space.vector(pb)
        return va.indices.sumOf { (va[it] * vb[it]).toDouble() }.toFloat()
    }

    /**
     * Mezcla por ánimo: lo del teléfono que encaja por su análisis y lo de internet por el género. Con el modelo nuevo
     * (mejora B), los ánimos de AcousticBrainz suman o restan con el peso [RankWeights.mood] del brazo del bandido, y lo
     * del teléfono sin análisis entra si encaja según ellos. Sin esos datos queda como antes.
     */
    fun mood(mood: Mood, remote: List<RemoteCandidate>): Mix {
        val audio = ia?.audio.orEmpty()
        val local = scoreLibrary().filter { rec ->
            model.features[rec.track.id]?.let(mood::matches) ?: audio[rec.track.id]?.let { IaAudioFit.mood(mood, it) >= MOOD_FIT } ?: false
        }
        val online = remote.map(::scoreRemote)
        val scored = (local + online).map { rec ->
            audio[rec.track.id]?.let { rec.copy(score = rec.score + weights.mood * (IaAudioFit.mood(mood, it) - MOOD_NEUTRAL)) } ?: rec
        }
        val items = finish(diversify(scored, config.mixSize))
        return Mix("mood-${mood.name}", MixKind.MOOD, mood.name, items)
    }

    /**
     * "Descubrimientos", como el Discover Mix de YouTube Music: en línea, **artistas que todavía no escuchas** (si hay
     * suficientes) y la misma selección toda la semana; sin red, lo de tu biblioteca que nunca sonó.
     */
    fun discoveries(remote: List<RemoteCandidate>): Mix? {
        val unheard = remote.filter { model.lastPlayed[it.track.id] == null }
        val newArtists = unheard.filter { candidate -> candidate.track.artist.artistKeys().none { it in model.artistWeights } }
        val week = model.nowMs / WEEK_MS
        val weekly = (newArtists.takeIf { it.size >= MIN_MIX * 2 } ?: unheard)
            .sortedBy { (it.track.id.value * WEEK_SALT + week).hashCode() }
        val pool = weekly.map(::scoreRemote).ifEmpty {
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

    private fun sameArtist(seed: Track, track: Track) = seed.artist.isNotBlank() && seed.artist.key() == track.artist.key()

    private fun sameGenre(seed: Track, track: Track) = Genres.classify(seed.genre)?.let { it == Genres.classify(track.genre) } == true

    @Suppress("UnusedReceiverParameter")
    private fun TasteModel.sharesArtistOrGenre(seed: Track, track: Track) = sameArtist(seed, track) || sameGenre(seed, track)

    private fun TasteModel.metadataSimilarityTo(seed: Track, track: Track): Float {
        val sameArtist = sameArtist(seed, track)
        val sameGenre = sameGenre(seed, track)
        return (if (sameArtist) SAME_ARTIST else 0f) + (if (sameGenre) SAME_GENRE else 0f) + METADATA_SHARE * metadataSimilarity(track)
    }

    companion object {
        const val FOR_YOU = "for-you"
        const val DISCOVERIES = "discoveries"
        private const val POOL_FACTOR = 3
        private const val RELATED_SHARE = 0.7f

        /** Lo mínimo que se parece lo que la plataforma sugiere después de una canción tuya. */
        private const val SIMILAR_FLOOR = 0.5f
        private const val SESSION_ARTIST = 0.9f
        private const val SESSION_RELATED = 0.6f
        private const val REMOTE_SHARE = 0.2f
        private const val MIN_MIX = 5

        /** Con menos géneros (o mixes por género) que esto, "Tus mixes" se arman por grupos de gusto como antes. */
        private const val MIN_GENRE_MIXES = 2
        private const val GENRE_ROUNDS = 2
        private const val ARTISTS_PER_MIX = 4
        private const val MIN_SECOND_ROUND = 2
        private const val LABEL_ARTISTS = 2
        private const val GENRE_TASTE = 0.45f
        private const val GENRE_ARTIST = 0.4f
        private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
        private const val WEEK_SALT = 31L
        private const val CLUSTER_SIM = 0.85f
        private const val CLUSTER_NOVELTY = 0.15f
        private const val SEED_SIM = 0.85f
        private const val KNOWN_SHARE = 2f / 3f
        private const val RECENT_REPEAT_DAYS = 3L
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val SEED_NOVELTY = 0.15f
        private const val RADIO_LAMBDA = 0.6f
        private const val SAME_ARTIST = 0.5f
        private const val SAME_GENRE = 0.3f
        private const val METADATA_SHARE = 0.2f

        /** Lo del teléfono sin análisis entra a una mezcla por ánimo si encaja al menos esto según AcousticBrainz. */
        private const val MOOD_FIT = 0.6f

        /** Encajar a medias no suma ni resta. */
        private const val MOOD_NEUTRAL = 0.5f
    }
}
