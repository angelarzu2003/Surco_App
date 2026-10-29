package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.TasteCluster
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.AudioAnalyzer
import dev.angel.sonora.core.domain.recommendation.SignalStore
import dev.angel.sonora.core.domain.recommendation.TasteStore
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.recommendation.VectorEngine
import dev.angel.sonora.core.domain.recommendation.VectorSpace
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/**
 * Foto del gusto en un momento: pesos por canción, artista y género, grupos de gusto, vector de sesión y el índice
 * de vectores de la biblioteca. Se arma una vez por actualización y se cierra al terminar (libera el índice nativo).
 */
internal class TasteModel(
    /** Lo que se puede recomendar: el teléfono y, con red, las canciones en línea ya analizadas. */
    val candidates: List<Track>,
    val tracks: Map<TrackId, Track>,
    val features: Map<TrackId, TrackFeatures>,
    private val positions: Map<TrackId, Int>,
    val space: VectorSpace?,
    val weights: Map<TrackId, Float>,
    val artistWeights: Map<String, Float>,
    val genreWeights: Map<ExploreGenre, Float>,
    val disliked: Set<TrackId>,
    val lastPlayed: Map<TrackId, Long>,
    val playCounts: Map<TrackId, Int>,
    val clusters: List<TasteCluster>,
    val session: FloatArray?,
    /** El vector de [session] no es de la sesión en curso sino de lo que sueles oír a esta hora. */
    val sessionFromTimeOfDay: Boolean = false,
    /** Me gusta de la más reciente a la más vieja. */
    val recentLikes: List<TrackId>,
    val seeds: List<TasteSeed>,
    val nowMs: Long,
) : AutoCloseable {

    fun position(id: TrackId): Int? = positions[id]

    private val maxArtist = artistWeights.values.maxOrNull()?.takeIf { it > 0f } ?: 1f
    private val maxGenre = genreWeights.values.maxOrNull()?.takeIf { it > 0f } ?: 1f

    /** −1…1: cuánto te gusta este artista comparado con tu favorito. */
    fun artistAffinity(artist: String): Float = ((artistWeights[artist.key()] ?: 0f) / maxArtist).coerceIn(-1f, 1f)

    fun genreAffinity(genre: String?): Float = Genres.classify(genre)?.let { ((genreWeights[it] ?: 0f) / maxGenre).coerceIn(-1f, 1f) } ?: 0f

    /** Similitud aproximada para canciones sin análisis: por artista y género. */
    fun metadataSimilarity(track: Track): Float =
        (ARTIST_SHARE * artistAffinity(track.artist) + GENRE_SHARE * genreAffinity(track.genre)).coerceIn(-1f, 1f)

    val hasProfile: Boolean get() = weights.values.count { it > 0f } >= MIN_POSITIVE || seeds.isNotEmpty()

    fun topArtists(count: Int): List<String> = artistWeights.entries.filter { it.value > 0f }
        .sortedByDescending { it.value }
        .take(count)
        .mapNotNull { (key, _) -> displayArtist[key] }

    fun topGenres(count: Int): List<ExploreGenre> =
        genreWeights.entries.filter { it.value > 0f }.sortedByDescending { it.value }.take(count).map { it.key }

    private val displayArtist: Map<String, String> =
        tracks.values.filter { it.artist.isNotBlank() }.associate { it.artist.key() to it.artist } +
            seeds.filter { it.kind == TasteSeed.Kind.ARTIST }.associate { it.value.key() to it.value }

    override fun close() {
        space?.close()
    }

    companion object {
        private const val ARTIST_SHARE = 0.6f
        private const val GENRE_SHARE = 0.4f

        /** Con menos canciones con peso positivo todavía no hay perfil (arranque en frío). */
        const val MIN_POSITIVE = 3

        fun String.key() = trim().lowercase()
    }
}

/** Arma el [TasteModel] desde Room y, si se pide, recalcula y guarda los grupos de gusto. */
internal class TasteModelLoader @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val featureStore: TrackFeaturesStore,
    private val signals: SignalStore,
    private val taste: TasteStore,
    private val vectors: VectorEngine,
    private val analyzer: AudioAnalyzer,
    private val config: RecommenderConfig,
    private val network: NetworkStatus,
    private val environment: RecommenderEnvironment,
) {

    suspend fun load(nowMs: Long, rebuildClusters: Boolean): TasteModel {
        val library = libraryRepository.observeTracks(TrackFilter.All).first()
        val events = signals.playEvents(nowMs - HISTORY_WINDOW_HALF_LIVES * config.signalHalfLife.inWholeMilliseconds)
        val feedback = signals.feedback()
        val weights = Signals.weights(events, feedback, signals.playlistAdds(), signals.downloads(), nowMs, config.signalHalfLife)
        val libraryIds = library.associateBy { it.id }
        val missing = (weights.keys + events.map { it.trackId }).filterNot(libraryIds::containsKey).distinct()
        val tracks = libraryIds + libraryRepository.getTracks(missing).associateBy { it.id }

        // También las canciones en línea que ya sonaron y se analizaron: forman parte del gusto.
        val features = featureStore.all().filter { it.version == analyzer.version && it.trackId in tracks }
        val featureList = features.sortedBy { it.trackId.value }
        val positions = featureList.withIndex().associate { (i, f) -> f.trackId to i }
        val space = featureList.takeIf { it.isNotEmpty() }?.let { list -> vectors.index(list.map { it.embedding }) }

        val seeds = taste.seeds()
        val (artistWeights, genreWeights) = affinities(weights, tracks, seeds)

        val clusters = if (rebuildClusters && space != null) {
            buildClusters(space, positions, weights, tracks, nowMs).also { taste.replaceClusters(it) }
        } else {
            taste.clusters()
        }
        val live = space?.let { sessionVector(it, positions, events, nowMs) }
        // Sin sesión en curso: el perfil de esta franja horaria (plan: "perfiles por franja horaria").
        val timeOfDay = if (live == null) space?.let { timeOfDayVector(it, positions, events, nowMs) } else null
        val session = live ?: timeOfDay

        val onlineAnalyzed = if (network.canStream.value) {
            features.mapNotNull { tracks[it.trackId] }.filter { it.id !in libraryIds }
        } else {
            emptyList()
        }
        return TasteModel(
            candidates = library + onlineAnalyzed,
            tracks = tracks,
            features = features.associateBy { it.trackId },
            positions = positions,
            space = space,
            weights = weights,
            artistWeights = artistWeights,
            genreWeights = genreWeights,
            disliked = feedback.filterValues { it.first == Feedback.DISLIKE }.keys,
            lastPlayed = events.groupBy { it.trackId }.mapValues { (_, list) -> list.maxOf { it.startedAtMs } },
            playCounts = events.filter { it.fraction >= COUNTED_FRACTION }.groupingBy { it.trackId }.eachCount(),
            clusters = clusters,
            session = session,
            sessionFromTimeOfDay = live == null && timeOfDay != null,
            recentLikes = feedback.filterValues { it.first == Feedback.LIKE }.entries.sortedByDescending { it.value.second }.map { it.key },
            seeds = seeds,
            nowMs = nowMs,
        )
    }

    /** Pesos por artista y por género: suma de los de sus canciones, más las semillas del primer uso. */
    private fun affinities(
        weights: Map<TrackId, Float>,
        tracks: Map<TrackId, Track>,
        seeds: List<TasteSeed>,
    ): Pair<Map<String, Float>, Map<ExploreGenre, Float>> {
        val artistWeights = HashMap<String, Float>()
        val genreWeights = HashMap<ExploreGenre, Float>()
        weights.forEach { (id, w) ->
            val track = tracks[id] ?: return@forEach
            if (track.artist.isNotBlank()) artistWeights.merge(track.artist.trim().lowercase(), w, Float::plus)
            Genres.classify(track.genre)?.let { genreWeights.merge(it, w, Float::plus) }
        }
        // Lo elegido en el primer uso cuenta como un "Me gusta" fresco.
        seeds.forEach { seed ->
            when (seed.kind) {
                TasteSeed.Kind.ARTIST -> artistWeights.merge(seed.value.trim().lowercase(), Signals.LIKE, Float::plus)
                TasteSeed.Kind.GENRE -> Genres.classify(seed.value)?.let { genreWeights.merge(it, Signals.LIKE, Float::plus) }
            }
        }
        return artistWeights to genreWeights
    }

    /** k-means (3–8 grupos) sobre las canciones con peso positivo; cada grupo se nombra con sus dos artistas top. */
    private fun buildClusters(
        space: VectorSpace,
        positions: Map<TrackId, Int>,
        weights: Map<TrackId, Float>,
        tracks: Map<TrackId, Track>,
        nowMs: Long,
    ): List<TasteCluster> {
        val positive = weights.filter { it.value > 0f && it.key in positions }.entries.sortedBy { it.key.value }
        if (positive.size < TasteModel.MIN_POSITIVE) return emptyList()
        val indices = positive.map { positions.getValue(it.key) }.toIntArray()
        val clusterWeights = positive.map { it.value }.toFloatArray()
        // Un grupo necesita varias canciones para significar algo: con poca historia hay menos grupos.
        val kMax = minOf(config.maxClusters, (positive.size / MIN_PER_CLUSTER).coerceAtLeast(1))
        val result = space.cluster(indices, clusterWeights, minOf(config.minClusters, kMax), kMax, CLUSTER_SEED)
        return result.centroids.indices
            .map { c ->
                val members = positive.filterIndexed { i, _ -> result.assignments[i] == c }
                val artists = members.groupBy { tracks[it.key]?.artist.orEmpty() }
                    .filterKeys { it.isNotBlank() }
                    .mapValues { (_, list) -> list.sumOf { it.value.toDouble() } }
                    .entries.sortedByDescending { it.value }
                    .take(LABEL_ARTISTS)
                    .joinToString(", ") { it.key }
                Triple(result.centroids[c], result.weights[c], artists)
            }
            .sortedByDescending { it.second }
            .mapIndexed { id, (centroid, weight, label) -> TasteCluster(id, centroid, weight, label, nowMs) }
    }

    /**
     * Media (con decaimiento) de lo que escuchaste completo en esta misma franja (madrugada, mañana, tarde, noche);
     * null si aún no hay suficientes escuchas analizadas en ella.
     */
    private fun timeOfDayVector(
        space: VectorSpace,
        positions: Map<TrackId, Int>,
        events: List<dev.angel.sonora.core.domain.model.PlayEvent>,
        nowMs: Long,
    ): FloatArray? {
        val band = TimeOfDay.of(nowMs, environment.zone)
        val matching = events.filter { it.fraction >= COUNTED_FRACTION && TimeOfDay.of(it.startedAtMs, environment.zone) == band }
            .mapNotNull { event -> positions[event.trackId]?.let { it to Signals.decay(nowMs - event.startedAtMs, config.signalHalfLife) } }
        if (matching.size < config.minTimeOfDayPlays) return null
        return space.weightedMean(matching.map { it.first }.toIntArray(), matching.map { it.second }.toFloatArray())
    }

    /** Media móvil exponencial de las últimas canciones de la sesión (la más reciente pesa [RecommenderConfig.sessionAlpha]). */
    private fun sessionVector(
        space: VectorSpace,
        positions: Map<TrackId, Int>,
        events: List<dev.angel.sonora.core.domain.model.PlayEvent>,
        nowMs: Long,
    ): FloatArray? {
        val recent = Signals.session(events, nowMs, config.sessionGap, config.sessionSize).mapNotNull { positions[it.trackId] }
        if (recent.isEmpty()) return null
        val alpha = config.sessionAlpha
        // Peso de la i-ésima (0 = la más vieja): α(1−α)^(n−1−i); la primera arrastra el resto de la masa.
        val n = recent.size
        val weights = FloatArray(n) { i ->
            if (i ==
                0
            ) {
                Math.pow(1.0 - alpha, (n - 1).toDouble()).toFloat()
            } else {
                alpha * Math.pow(1.0 - alpha, (n - 1 - i).toDouble()).toFloat()
            }
        }
        return space.weightedMean(recent.toIntArray(), weights)
    }

    private companion object {
        /** Más allá de unas cuantas vidas medias el peso es despreciable: no hace falta leerlo. */
        const val HISTORY_WINDOW_HALF_LIVES = 6
        const val COUNTED_FRACTION = 0.5f
        const val CLUSTER_SEED = 20_261_024L
        const val LABEL_ARTISTS = 2
        const val MIN_PER_CLUSTER = 4
    }
}

/** Franjas del día para el perfil de contexto. */
internal enum class TimeOfDay {
    NIGHT,
    MORNING,
    AFTERNOON,
    EVENING,
    ;

    companion object {
        private const val MORNING_FROM = 6
        private const val AFTERNOON_FROM = 12
        private const val EVENING_FROM = 18

        fun of(epochMs: Long, zone: ZoneId): TimeOfDay {
            val hour = Instant.ofEpochMilli(epochMs).atZone(zone).hour
            return when {
                hour < MORNING_FROM -> NIGHT
                hour < AFTERNOON_FROM -> MORNING
                hour < EVENING_FROM -> AFTERNOON
                else -> EVENING
            }
        }
    }
}
