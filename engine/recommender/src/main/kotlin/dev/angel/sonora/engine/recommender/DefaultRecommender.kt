package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.TasteSummary
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.AudioAnalyzer
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.recommendation.ServedRecommendation
import dev.angel.sonora.core.domain.recommendation.SignalStore
import dev.angel.sonora.core.domain.recommendation.TasteStore
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import dev.angel.sonora.engine.recommender.TasteModel.Companion.key
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Reloj y azar inyectables: las pruebas fijan la hora y la semilla. */
class RecommenderEnvironment(val nowMs: () -> Long, val random: Random, val zone: ZoneId = ZoneId.systemDefault())

/**
 * Recomendador en el teléfono (sección "Motor de recomendación" del plan): perfil con grupos de gusto y sesión,
 * candidatas locales y en línea, ranking con pesos que ajusta un bandido y MMR. Nada sale del teléfono salvo las
 * búsquedas a los catálogos abiertos (artista o género, nunca el historial).
 */
@Singleton
class DefaultRecommender @Inject internal constructor(
    private val loader: TasteModelLoader,
    private val catalog: OnlineCatalog,
    private val similarArtists: SimilarArtistsSource,
    private val network: NetworkStatus,
    private val signals: SignalStore,
    private val taste: TasteStore,
    private val featureStore: TrackFeaturesStore,
    private val analyzer: AudioAnalyzer,
    private val settings: SettingsRepository,
    private val config: RecommenderConfig,
    private val environment: RecommenderEnvironment,
    @RecommenderScope private val scope: CoroutineScope,
) : Recommender {

    private val bandit = Bandit(config.baseWeights, environment.random)
    private val home = MutableStateFlow<HomeRecommendations?>(null)
    private val topArtists = MutableStateFlow<List<String>>(emptyList())
    private val refreshLock = Mutex()
    private var lastRefreshMs = 0L
    private var playsSinceRefresh = 0

    override fun observeHome(): Flow<HomeRecommendations> = home
        .onStart {
            val stale = environment.nowMs() - lastRefreshMs > STALE_AFTER.inWholeMilliseconds
            if (home.value == null || stale) scope.launch { refreshSafely() }
        }
        .filterNotNull()

    override suspend fun refresh() = refreshLock.withLock {
        val now = environment.nowMs()
        loader.load(now, rebuildClusters = true).use { model ->
            topArtists.value = model.topArtists(TOP_ARTISTS)
            val arm = bandit.choose(taste.banditArms())
            val needsOnboarding = !settings.settings.first().recommendations.onboardingDone && !model.hasProfile
            // Al abrir la app, Inicio no espera a internet (cada fuente puede tardar segundos): primero lo del teléfono.
            if (home.value == null && network.canStream.value) {
                home.value = buildHome(MixBuilder(model, bandit.arms.getValue(arm), config), RemotePool.EMPTY, needsOnboarding)
                    .copy(provisional = true)
            }
            val result = buildHome(MixBuilder(model, bandit.arms.getValue(arm), config), remotePool(model), needsOnboarding)
            serve(arm, listOfNotNull(result.forYou, result.similarTo, result.discoveries) + result.clusterMixes, now)
            home.value = result
            lastRefreshMs = now
            playsSinceRefresh = 0
        }
    }

    override suspend fun radio(seed: Track): Mix = withModel { model, builder, arm ->
        val remote = if (network.canStream.value) remoteForSeed(seed) else emptyList()
        builder.radio(seed, remote).also { serve(arm, listOf(it), model.nowMs) }
    }

    override suspend fun mood(mood: Mood): Mix = withModel { model, builder, arm ->
        val remote = if (network.canStream.value) {
            Genres.forMood(mood).firstNotNullOfOrNull { genre ->
                trending(genre).takeIf { it.isNotEmpty() }
                    ?.map { RemoteCandidate(it.first, it.second, it.third, RecommendationReason.Discovery(genre.name)) }
            }.orEmpty()
        } else {
            emptyList()
        }
        builder.mood(mood, remote).also { serve(arm, listOf(it), model.nowMs) }
    }

    private suspend fun <T> withModel(block: suspend (TasteModel, MixBuilder, String) -> T): T =
        loader.load(environment.nowMs(), rebuildClusters = false).use { model ->
            val arm = bandit.choose(taste.banditArms())
            block(model, MixBuilder(model, bandit.arms.getValue(arm), config), arm)
        }

    /** Premio = no se saltó antes de la mitad. Cada pocas escuchas se rehace Inicio para seguir la sesión. */
    override suspend fun onPlayed(event: PlayEvent) {
        if (settings.settings.first().recommendations.historyPaused) return
        if (event.origin == PlayOrigin.RECOMMENDATION) {
            taste.served(event.trackId)?.let { served ->
                val skipped = event.endReason == PlayEndReason.SKIPPED && event.fraction < SKIP_FRACTION
                taste.updateArm(served.arm, success = !skipped)
            }
        }
        if (++playsSinceRefresh >= REFRESH_EVERY_PLAYS) scope.launch { refreshSafely() }
    }

    override suspend fun explain(id: TrackId): RecommendationReason? = taste.served(id)?.reason

    override suspend fun saveSeeds(seeds: List<TasteSeed>) {
        taste.setSeeds(seeds)
        settings.updateRecommendations { it.copy(onboardingDone = true) }
        refreshSafely()
    }

    override fun observeSummary(): Flow<TasteSummary> = combine(
        signals.observePlayEventCount(),
        taste.observeClusters(),
        taste.observeSeeds(),
        featureStore.observeProgress(analyzer.version, config.analysisMaxAttempts),
        topArtists,
    ) { events, clusters, seeds, progress, artists ->
        TasteSummary(events, 0, 0, clusters, seeds, artists, progress)
    }.map { summary ->
        val feedback = signals.feedback().values
        summary.copy(likes = feedback.count { it.first == Feedback.LIKE }, dislikes = feedback.count { it.first == Feedback.DISLIKE })
    }

    override suspend fun forgetMe() {
        signals.clearHistory()
        taste.clearAll()
        settings.updateRecommendations { it.copy(onboardingDone = false) }
        topArtists.value = emptyList()
        refreshSafely()
    }

    private suspend fun refreshSafely() {
        try {
            refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") _: Exception,
        ) {
            // Sin recomendaciones nuevas Inicio sigue mostrando lo anterior; no vale la pena tumbar la app.
        }
    }

    private suspend fun serve(arm: String, mixes: List<Mix>, nowMs: Long) {
        val served = mixes.flatMap { it.items }.distinctBy { it.track.id }.map { ServedRecommendation(it.track.id, arm, it.reason, nowMs) }
        taste.recordServed(served)
    }

    private fun buildHome(builder: MixBuilder, pool: RemotePool, needsOnboarding: Boolean) = HomeRecommendations(
        forYou = builder.forYou(pool.affinity, pool.exploration),
        clusterMixes = builder.clusterMixes(),
        similarTo = builder.similarTo(),
        discoveries = builder.discoveries(pool.exploration + pool.affinity.filter { it.reason is RecommendationReason.Artist }),
        needsOnboarding = needsOnboarding,
    )

    private class RemotePool(val affinity: List<RemoteCandidate>, val exploration: List<RemoteCandidate>) {
        companion object {
            val EMPTY = RemotePool(emptyList(), emptyList())
        }
    }

    /**
     * En línea: canciones de tus artistas top y semillas (búsqueda por nombre) y tendencias de tus géneros;
     * exploración con tendencias de géneros vecinos. Cada consulta tiene tiempo límite y las que fallan se omiten.
     */
    private suspend fun remotePool(model: TasteModel): RemotePool = coroutineScope {
        if (!network.canStream.value) return@coroutineScope RemotePool.EMPTY
        val artists = (
            model.seeds.filter {
                it.kind == TasteSeed.Kind.ARTIST
            }.map { it.value } + model.topArtists(TOP_ARTISTS)
            ).distinctBy { it.key() }.take(TOP_ARTISTS)
        val genres = (model.topGenres(TOP_GENRES)).ifEmpty { listOf(ExploreGenre.POP) }
        val neighbors = genres.flatMap(Genres::neighbors).distinct().filterNot { it in genres }
        val explore = (neighbors.ifEmpty { ExploreGenre.entries - genres.toSet() }).shuffled(environment.random).take(EXPLORE_GENRES)

        val byArtist = artists.map { artist ->
            async { searchArtist(artist).map { RemoteCandidate(it.first, it.second, it.third, reasonForArtist(model, artist)) } }
        }
        val related = artists.take(RELATED_SOURCES).map { artist -> async { relatedTo(model, artist) } }
        val byGenre = genres.map { genre ->
            async { trending(genre).map { RemoteCandidate(it.first, it.second, it.third, RecommendationReason.Popular) } }
        }
        val exploring = explore.map { genre ->
            async { trending(genre).map { RemoteCandidate(it.first, it.second, it.third, RecommendationReason.Discovery(genre.name)) } }
        }
        val affinity = (byArtist.awaitAll().flatten() + related.awaitAll().flatten() + byGenre.awaitAll().flatten())
            .filterNot { it.track.id in model.disliked }
        RemotePool(affinity.distinctBy { it.track.id }, exploring.awaitAll().flatten().filterNot { it.track.id in model.disliked })
    }

    /** Artistas que la gente escucha junto a [artist] (ListenBrainz) y que todavía no están en tu perfil. */
    private suspend fun relatedTo(model: TasteModel, artist: String): List<RemoteCandidate> = coroutineScope {
        val known = model.artistWeights.keys
        guarded { similarArtists.similarTo(artist, RELATED_PER_ARTIST + known.size) }
            .filterNot { it.key() in known }
            .take(RELATED_PER_ARTIST)
            .map { name ->
                async {
                    searchArtist(name).map {
                        RemoteCandidate(it.first, it.second, it.third, RecommendationReason.RelatedArtist(name, artist))
                    }
                }
            }
            .awaitAll()
            .flatten()
    }

    private fun reasonForArtist(model: TasteModel, artist: String): RecommendationReason =
        if (model.seeds.any { it.kind == TasteSeed.Kind.ARTIST && it.value.key() == artist.key() }) {
            RecommendationReason.Seed(artist)
        } else {
            RecommendationReason.Artist(artist)
        }

    private suspend fun remoteForSeed(seed: Track): List<RemoteCandidate> = coroutineScope {
        val reason = RecommendationReason.SimilarTo(seed.title, seed.artist)
        val byArtist = async { seed.artist.takeIf { it.isNotBlank() }?.let { searchArtist(it) }.orEmpty() }
        val byGenre = async { Genres.classify(seed.genre)?.let { trending(it) }.orEmpty() }
        val byRelated = async {
            val names = seed.artist.takeIf {
                it.isNotBlank()
            }?.let { guarded { similarArtists.similarTo(it, RELATED_PER_ARTIST) } }.orEmpty()
            names.flatMap { searchArtist(it) }
        }
        (byArtist.await() + byRelated.await() + byGenre.await()).filter {
            it.first.id != seed.id
        }.map { RemoteCandidate(it.first, it.second, it.third, reason) }
    }

    /** Resultados de una búsqueda por nombre de artista (todas las fuentes activas), ya guardados con id. */
    private suspend fun searchArtist(artist: String): List<Triple<Track, Int, Int>> = guarded {
        val results = catalog.search(artist).bySource.values.flatten()
        val matching = results.filter { it.artist.key().contains(artist.key()) || artist.key().contains(it.artist.key()) }
        save(matching.ifEmpty { results }.take(config.remoteCandidatesPerQuery))
    }

    private suspend fun trending(genre: ExploreGenre): List<Triple<Track, Int, Int>> = guarded {
        // Sin género equivalente en Audius, su lista sería la general (cualquier cosa): ahí solo Jamendo.
        val sources = catalog.availableSources.first()
            .filter { (it == TrackSource.AUDIUS && genre.audiusGenre != null) || it == TrackSource.JAMENDO }
        val tracks = sources.flatMap { source -> guarded { catalog.trending(source, genre) } }
        save(tracks.take(config.remoteCandidatesPerQuery))
    }

    private suspend fun save(tracks: List<RemoteTrack>): List<Triple<Track, Int, Int>> {
        if (tracks.isEmpty()) return emptyList()
        val saved = catalog.save(tracks)
        return saved.mapIndexed { i, track -> Triple(track, i, saved.size) }
    }

    private suspend fun <T> guarded(block: suspend () -> List<T>): List<T> = try {
        withTimeoutOrNull(REMOTE_TIMEOUT) { block() }.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Una fuente caída no impide recomendar con lo demás.
        @Suppress("TooGenericExceptionCaught") _: Exception,
    ) {
        emptyList()
    }

    private companion object {
        val STALE_AFTER = 30.minutes
        val REMOTE_TIMEOUT = 8.seconds
        const val TOP_ARTISTS = 3
        const val TOP_GENRES = 2
        const val EXPLORE_GENRES = 2
        const val SKIP_FRACTION = 0.5f

        /** De tus artistas top, para cuántos se piden similares, y cuántos similares por artista. */
        const val RELATED_SOURCES = 2
        const val RELATED_PER_ARTIST = 3
        const val REFRESH_EVERY_PLAYS = 5
    }
}
