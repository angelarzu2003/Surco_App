package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.TasteCluster
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.AudioAnalyzer
import dev.angel.sonora.core.domain.recommendation.ServedRecommendation
import dev.angel.sonora.core.domain.recommendation.SignalStore
import dev.angel.sonora.core.domain.recommendation.TasteStore
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.recommendation.VectorEngine
import dev.angel.sonora.core.domain.recommendation.VectorSpace
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.engine.recommender.TasteModel.Companion.artistKeys
import dev.angel.sonora.engine.recommender.TasteModel.Companion.key
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.shareIn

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
    /** Lo que está en el teléfono: alimenta el gusto, pero no se recomienda mientras haya música en línea. */
    val phone: PhoneLibrary = PhoneLibrary(emptyList()),
    /** Lo recomendado hace poco, de lo más nuevo a lo más viejo. */
    val served: List<ServedRecommendation> = emptyList(),
    /** Artistas de cada grupo de gusto (por su posición en [clusters]), del que más pesa al que menos. */
    val clusterArtists: Map<Int, List<String>> = emptyMap(),
    /** Artistas (ya como claves) de la sesión en curso, para seguirla también con música sin analizar. */
    val sessionArtists: Set<String> = emptySet(),
    /** Las últimas escuchas, de la más vieja a la más nueva (para la IA, ADR 0035). */
    val history: List<PlayEvent> = emptyList(),
) : AutoCloseable {

    fun position(id: TrackId): Int? = positions[id]

    /** Lo que se salta o se termina en la sesión en curso (mejora C): baja o sube a un artista en las tandas siguientes. */
    val sessionReaction: SessionReaction by lazy { SessionReaction.of(history, tracks, nowMs) }

    private val maxArtist = artistWeights.values.maxOrNull()?.takeIf { it > 0f } ?: 1f
    private val maxGenre = genreWeights.values.maxOrNull()?.takeIf { it > 0f } ?: 1f

    /** −1…1: cuánto te gusta este artista comparado con tu favorito. En "A, B" cuenta el que más te gusta. */
    fun artistAffinity(artist: String): Float {
        val known = artist.artistKeys().mapNotNull { artistWeights[it] }
        val weight = known.maxOrNull()?.takeIf { it > 0f } ?: known.minOrNull() ?: 0f
        return (weight / maxArtist).coerceIn(-1f, 1f)
    }

    /** Lo que ya rechazaste: "No me gusta" en cualquier fuente y artistas que saltas siempre. */
    private val dislikedSongs: Set<String> = disliked.mapNotNull { tracks[it] }.mapTo(HashSet()) { SongIdentity.key(it) }

    fun rejects(title: String, artist: String): Boolean =
        SongIdentity.key(title, artist) in dislikedSongs || artistAffinity(artist) < BLOCKED_AFFINITY

    /**
     * Artistas por los que buscar música nueva: tus favoritos siempre y el resto sorteado según lo que pesan, así cada
     * actualización recorre una parte distinta de tu gusto en vez de repetir los mismos tres.
     */
    fun sampleArtists(count: Int, random: Random): List<String> {
        val ranked = artistWeights.entries.filter { it.value > 0f && it.key in displayArtist }.sortedByDescending { it.value }
        val fixed = ranked.take((count + 1) / 2)
        val pool = ranked.drop(fixed.size).take(ARTIST_SAMPLE_POOL).toMutableList()
        val sampled = ArrayList<Map.Entry<String, Float>>()
        while (sampled.size < count - fixed.size && pool.isNotEmpty()) {
            var target = random.nextFloat() * pool.sumOf { it.value.toDouble() }.toFloat()
            val index = pool.indexOfFirst { entry ->
                target -= entry.value
                target <= 0f
            }.takeIf { it >= 0 } ?: pool.lastIndex
            sampled += pool.removeAt(index)
        }
        return (fixed + sampled).mapNotNull { displayArtist[it.key] }
    }

    /** Canciones de las que pedir "a continuación": lo último que te gustó y lo que más pesa, de artistas distintos. */
    fun seedTracks(count: Int): List<Track> = seedCandidates().take(count).toList()

    /**
     * Para las tandas que siguen en Inicio: la mitad son tus favoritas de siempre y la otra mitad se sortea entre las
     * siguientes [SEED_ROTATION_POOL], así cada vez se piden radios de otras canciones tuyas (más canciones distintas).
     */
    fun seedTracks(count: Int, random: Random): List<Track> {
        val ranked = seedCandidates().filter(::isMusicSeed).take(SEED_ROTATION_POOL).toList()
        val fixed = ranked.take((count + 1) / 2)
        return fixed + ranked.drop(fixed.size).shuffled(random).take(count - fixed.size)
    }

    /** Canciones distintas que escuchaste de cada artista (para saber si un "artista" es de verdad uno tuyo). */
    private val songsByArtist: Map<String, Int> by lazy {
        weights.filterValues { it > 0f }.keys.mapNotNull(tracks::get).groupingBy { it.artist.key() }.eachCount()
    }

    /**
     * Semilla que rota: con Me gusta o de un artista del que escuchaste [MIN_SEED_ARTIST_SONGS] canciones, y que parezca
     * música. En la prueba del 28/11 una semilla sorteada era un video suelto y su radio trajo noticias y videojuegos
     * ("Mexican Army Black Hawk…", "Call of Duty has abandoned itself…").
     */
    private fun isMusicSeed(track: Track): Boolean = (track.liked || (songsByArtist[track.artist.key()] ?: 0) >= MIN_SEED_ARTIST_SONGS) &&
        Recommendable.soundsLikeMusic(track.title, track.artist)

    private fun seedCandidates(): Sequence<Track> = recentLikes
        .plus(weights.entries.filter { it.value > 0f }.sortedByDescending { it.value }.map { it.key })
        .asSequence()
        .distinct()
        .filterNot { it in disliked }
        .mapNotNull(tracks::get)
        .filter { it.title.isNotBlank() }
        .distinctBy { it.artist.key() }

    /** La canción para "Similar a…": la que más te gustó hace poco o, si no, la última que sonó. */
    fun similarSeed(): Track? = (recentLikes + lastPlayed.entries.sortedByDescending { it.value }.map { it.key })
        .firstNotNullOfOrNull(tracks::get)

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

    /**
     * Tus artistas por género, del género que más escuchas al que menos: el de cada artista es el que más se repite en
     * las etiquetas de sus canciones (pesado por escuchas). Los artistas sin canciones etiquetadas no entran; dentro de
     * cada género, del que más te gusta al que menos. Se calcula una sola vez por carga (lo piden la búsqueda en línea y
     * los mixes).
     */
    fun genreGroups(): List<GenreGroup> = cachedGenreGroups

    private val cachedGenreGroups: List<GenreGroup> by lazy { computeGenreGroups() }

    private fun computeGenreGroups(): List<GenreGroup> {
        val votes = HashMap<String, HashMap<ExploreGenre, Int>>()
        tracks.values.forEach { track ->
            val genre = Genres.classify(track.genre) ?: return@forEach
            val weight = (playCounts[track.id] ?: 0) + 1
            track.artist.artistKeys().forEach { artist -> votes.getOrPut(artist) { HashMap() }.merge(genre, weight, Int::plus) }
        }
        val byGenre = votes.entries
            .filter { (artistWeights[it.key] ?: 0f) > 0f && it.key in displayArtist }
            .groupBy({ it.value.maxBy { vote -> vote.value }.key }, { it.key })
        return byGenre.entries
            .sortedByDescending { (genre, artists) ->
                genreWeights[genre] ?: artists.sumOf { artistWeights[it]?.toDouble() ?: 0.0 }.toFloat()
            }
            .map { (genre, artists) ->
                GenreGroup(genre, artists.sortedByDescending { artistWeights[it] ?: 0f }.mapNotNull(displayArtist::get))
            }
    }

    /** Tus artistas (del que más te gusta al que menos) que no tienen ninguna canción con género. */
    fun artistsWithoutGenre(count: Int): List<String> {
        val tagged = tracks.values.filterNot { it.genre.isNullOrBlank() }.flatMapTo(HashSet()) { it.artist.artistKeys() }
        return artistWeights.entries.filter { it.value > 0f && it.key !in tagged }
            .sortedByDescending { it.value }
            .mapNotNull { displayArtist[it.key] }
            .take(count)
    }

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

        /** Por debajo de esto (comparado con tu favorito) el artista no se recomienda: lo saltas o le diste "No me gusta". */
        private const val BLOCKED_AFFINITY = -0.25f

        /** De cuántos artistas después de tus favoritos se sortean los demás. */
        private const val ARTIST_SAMPLE_POOL = 15

        /** De cuántas de tus favoritas se sortean las semillas que rotan. */
        private const val SEED_ROTATION_POOL = 20
        private const val MIN_SEED_ARTIST_SONGS = 2

        fun String.key() = trim().lowercase()

        /** La clave del nombre completo y la de cada persona de "A, B feat. C", en el mismo formato de [key]. */
        fun String.artistKeys(): Set<String> = setOf(key()) + SongIdentity.artists(this)
    }
}

/** Un género que escuchas y tus artistas de ese género (nombres como se muestran), del favorito al último. */
internal data class GenreGroup(val genre: ExploreGenre, val artists: List<String>)

/** Arma el [TasteModel] desde Room y, si se pide, recalcula y guarda los grupos de gusto. */
@Singleton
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
    private val genreFill: ArtistGenreFill,
    @RecommenderScope scope: CoroutineScope,
) {
    private val sharedSpace = SharedVectorSpace(vectors)

    /**
     * La biblioteca entera, leída una vez y compartida mientras se use: antes se releía de la base cifrada en cada
     * actualización de Inicio, radio y estado de ánimo (los mixes infinitos piden radio cada vez que quedan pocas). Room
     * vuelve a emitir cuando cambian sus tablas (canciones, Me gusta, descargas), así que el valor sigue al día. Tras
     * [KEEP_LIBRARY_MS] sin uso se suelta, y `replayExpirationMillis = 0` hace que la siguiente carga vuelva a leer: con
     * el valor por defecto se quedaría para siempre con la biblioteca vieja. Lo analizado ya se guarda en memoria en
     * su propio almacén (2.0.9) y lo barato (historial, pesos, sesión) se sigue leyendo en cada carga, al día.
     *
     * Si no se puede leer (el teléfono lleno), quien espera recibe el error y se intenta de nuevo. Sin eso la espera no
     * terminaba nunca: ni recomendaciones ni radio hasta cerrar y abrir Surco.
     */
    private val sharedLibrary = libraryRepository.observeTracks(TrackFilter.All)
        .map { Result.success(it) }
        .retryWhen { cause, _ ->
            if (cause !is Exception) return@retryWhen false
            emit(Result.failure(cause))
            delay(READ_AGAIN_MS)
            true
        }
        .shareIn(
            scope,
            SharingStarted.WhileSubscribed(stopTimeoutMillis = KEEP_LIBRARY_MS, replayExpirationMillis = 0),
            replay = 1,
        )

    /** Pregunta en línea el género de los artistas que más escuchas y no tienen ninguno (de a pocos). */
    suspend fun learnGenres(artists: List<String>) {
        if (network.canStream.value) genreFill.learn(artists, GENRES_PER_REFRESH)
    }

    suspend fun load(nowMs: Long, rebuildClusters: Boolean): TasteModel {
        var leased: VectorSpace? = null
        var ready = false
        try {
            return build(nowMs, rebuildClusters) { leased = it }.also { ready = true }
        } finally {
            // Si falla o se cancela a medias nadie más lo devuelve: el índice viejo se quedaba en memoria.
            if (!ready) leased?.close()
        }
    }

    private suspend fun build(nowMs: Long, rebuildClusters: Boolean, onLease: (VectorSpace) -> Unit): TasteModel {
        // Lo que no trae etiqueta de género toma el de su artista.
        val library = genreFill.fill(sharedLibrary.first().getOrThrow())
        val allEvents = signals.playEvents(nowMs - HISTORY_WINDOW_HALF_LIVES * config.signalHalfLife.inWholeMilliseconds)
        val feedback = signals.feedback()
        val allWeights = Signals.weights(allEvents, feedback, signals.playlistAdds(), signals.downloads(), nowMs, config.signalHalfLife)
        val libraryIds = library.associateBy { it.id }
        val served = taste.servedSince(nowMs - config.servedMemory.inWholeMilliseconds)
        val missing = (allWeights.keys + allEvents.map { it.trackId } + served.map { it.trackId })
            .filterNot(libraryIds::containsKey).distinct()
        val tracks = libraryIds + genreFill.fill(libraryRepository.getTracks(missing)).associateBy { it.id }
        val music = musicIn(tracks)
        val weights = allWeights.filterKeys(music)
        val events = allEvents.filter { music(it.trackId) }

        // También las canciones en línea que ya sonaron y se analizaron: forman parte del gusto.
        val features = featureStore.all().filter { it.version == analyzer.version && it.trackId in tracks }
        val featureList = features.sortedBy { it.trackId.value }
        val positions = featureList.withIndex().associate { (i, f) -> f.trackId to i }
        // El mismo índice mientras lo analizado no cambie (antes se rehacía en cada actualización).
        val space = featureList.takeIf { it.isNotEmpty() }?.let { list ->
            sharedSpace.lease(list.map { it.trackId }) { list.map { it.embedding } }.also(onLease)
        }

        val seeds = taste.seeds()
        val (artistWeights, genreWeights) = affinities(weights, tracks, seeds)

        val rebuilt = if (rebuildClusters && space != null) buildClusters(space, positions, weights, tracks, nowMs) else null
        rebuilt?.let { taste.replaceClusters(it.first) }
        val clusters = rebuilt?.first ?: taste.clusters()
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
            // Como "No me gusta": lo que saltaste al principio varias veces y nunca escuchaste completo.
            disliked = feedback.filterValues { it.first == Feedback.DISLIKE }.keys +
                Signals.skippedOften(allEvents).filterNot { feedback[it]?.first == Feedback.LIKE },
            // Todo lo que sonó, también lo que no cuenta como gusto: así no se vuelve a servir enseguida.
            lastPlayed = allEvents.groupBy { it.trackId }.mapValues { (_, list) -> list.maxOf { it.startedAtMs } },
            playCounts = events.filter { it.fraction >= COUNTED_FRACTION }.groupingBy { it.trackId }.eachCount(),
            clusters = clusters,
            session = session,
            sessionFromTimeOfDay = live == null && timeOfDay != null,
            recentLikes = feedback.filterValues { it.first == Feedback.LIKE }.entries.sortedByDescending { it.value.second }.map { it.key },
            history = events.sortedBy { it.startedAtMs }.takeLast(IA_HISTORY),
            seeds = seeds,
            nowMs = nowMs,
            phone = PhoneLibrary(library),
            served = served,
            clusterArtists = rebuilt?.second.orEmpty(),
            sessionArtists = Signals.session(events, nowMs, config.sessionGap, config.sessionSize)
                .mapNotNull { tracks[it.trackId]?.artist?.takeIf(String::isNotBlank) }
                .flatMapTo(HashSet()) { it.artistKeys() },
        )
    }

    /**
     * Un anuncio o un pódcast que sonó (desde una recomendación de antes del filtro, por ejemplo) no es parte del gusto:
     * no suma a artistas ni géneros, no forma grupos ("Mi mix") ni cuenta para la sesión. Sin borrar nada: el historial
     * sigue ahí y se recalcula en cada carga. Lo que no se encuentra cuenta como música (no hay cómo saberlo).
     */
    private fun musicIn(tracks: Map<TrackId, Track>): (TrackId) -> Boolean = { id ->
        tracks[id]?.let { Recommendable.soundsLikeMusic(it.title, it.artist) } ?: true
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
            if (track.artist.isNotBlank()) {
                val full = track.artist.key()
                artistWeights.merge(full, w, Float::plus)
                // En "A, B" también suman A y B: lo que oyes con colaboraciones cuenta para cada quien.
                (track.artist.artistKeys() - full).forEach { artistWeights.merge(it, w * COLLABORATOR_SHARE, Float::plus) }
            }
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
    ): Pair<List<TasteCluster>, Map<Int, List<String>>> {
        val positive = weights.filter { it.value > 0f && it.key in positions }.entries.sortedBy { it.key.value }
        if (positive.size < TasteModel.MIN_POSITIVE) return emptyList<TasteCluster>() to emptyMap()
        val indices = positive.map { positions.getValue(it.key) }.toIntArray()
        val clusterWeights = positive.map { it.value }.toFloatArray()
        // Un grupo necesita varias canciones para significar algo: con poca historia hay menos grupos.
        val kMax = minOf(config.maxClusters, (positive.size / MIN_PER_CLUSTER).coerceAtLeast(1))
        val result = space.cluster(indices, clusterWeights, minOf(config.minClusters, kMax), kMax, CLUSTER_SEED)
        val groups = result.centroids.indices
            .map { c ->
                val members = positive.filterIndexed { i, _ -> result.assignments[i] == c }
                val artists = members.groupBy { tracks[it.key]?.artist.orEmpty() }
                    .filterKeys { it.isNotBlank() }
                    .mapValues { (_, list) -> list.sumOf { it.value.toDouble() } }
                    .entries.sortedByDescending { it.value }
                    .map { it.key }
                Triple(result.centroids[c], result.weights[c], artists)
            }
            .sortedByDescending { it.second }
        val clusters = groups.mapIndexed { id, (centroid, weight, artists) ->
            TasteCluster(id, centroid, weight, artists.take(LABEL_ARTISTS).joinToString(", "), nowMs)
        }
        return clusters to groups.withIndex().associate { (id, group) -> id to group.third }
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

    internal companion object {
        /** Cuánto se conserva la biblioteca sin que nadie la pida. */
        const val KEEP_LIBRARY_MS = 60_000L

        /** Si no se pudo leer, cuándo se intenta otra vez. */
        const val READ_AGAIN_MS = 5_000L

        /** Más allá de unas cuantas vidas medias el peso es despreciable: no hace falta leerlo. */
        private const val HISTORY_WINDOW_HALF_LIVES = 6

        /** Artistas sin género por los que se pregunta en cada actualización de Inicio (una consulta cada uno). */
        private const val GENRES_PER_REFRESH = 15
        private const val COUNTED_FRACTION = 0.5f

        /** Escuchas que se guardan para la IA (usa las últimas 50 que estén en su mapa). */
        private const val IA_HISTORY = 200
        private const val CLUSTER_SEED = 20_261_024L
        private const val LABEL_ARTISTS = 2
        private const val MIN_PER_CLUSTER = 4

        /** Lo que suma cada persona de una colaboración; la canción cuenta entera para el nombre completo. */
        private const val COLLABORATOR_SHARE = 0.5f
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
