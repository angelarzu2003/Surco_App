package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RankWeights
import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.Recommendation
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
import dev.angel.sonora.core.domain.recommendation.SongIdentities
import dev.angel.sonora.core.domain.recommendation.TasteStore
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.repository.BlockedArtists
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.domain.streaming.RelatedTracksSource
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import dev.angel.sonora.engine.recommender.TasteModel.Companion.artistKeys
import dev.angel.sonora.engine.recommender.TasteModel.Companion.key
import dev.angel.sonora.engine.recommender.ia.IaKeys
import dev.angel.sonora.engine.recommender.ia.IaPlay
import dev.angel.sonora.engine.recommender.ia.IaScorer
import dev.angel.sonora.engine.recommender.ia.IaSong
import dev.angel.sonora.engine.recommender.ia.asSeed
import dev.angel.sonora.engine.recommender.ia.toRemote
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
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
 * Recomendador en el teléfono (sección "Motor de recomendación" del plan): el gusto se aprende de todo lo que escuchas,
 * también de tus archivos, pero lo que se recomienda es música en línea que no tengas ya: lo del teléfono ya lo elegiste.
 * Solo sin conexión (o si ningún catálogo responde) las listas se arman con el teléfono.
 *
 * Las candidatas salen de tus artistas, de sus parientes, de lo que la plataforma sugiere después de tus canciones y de
 * tus géneros; se fusionan por puntos en común ([CandidateFusion]) y se ordenan con los pesos que ajusta un bandido.
 * Nada sale del teléfono salvo esas consultas (un artista, una canción o un género; nunca el historial).
 */
@Singleton
class DefaultRecommender @Inject internal constructor(
    private val loader: TasteModelLoader,
    private val catalog: OnlineCatalog,
    private val similarArtists: SimilarArtistsSource,
    private val relatedTracks: Set<@JvmSuppressWildcards RelatedTracksSource>,
    private val network: NetworkStatus,
    private val signals: SignalStore,
    private val taste: TasteStore,
    private val featureStore: TrackFeaturesStore,
    private val analyzer: AudioAnalyzer,
    private val settings: SettingsRepository,
    private val config: RecommenderConfig,
    private val environment: RecommenderEnvironment,
    @RecommenderScope private val scope: CoroutineScope,
    private val blockedArtists: BlockedArtists = BlockedArtists.NONE,
    private val ia: IaScorer = IaScorer.NONE,
    identities: SongIdentities = SongIdentities.NONE,
) : Recommender {

    /** La IA de recomendaciones si se eligió y está (ADR 0035); si no, todo sigue con el algoritmo de siempre. */
    private val iaRanking = IaRanking(ia, identities)

    /** Claves de los artistas bloqueados; se leen al empezar cada recomendación. */
    @Volatile private var blocked: Set<String> = emptySet()

    private suspend fun loadBlocked() {
        blocked = blockedArtists.all().mapTo(HashSet()) { it.key() }
    }

    override suspend fun blockArtist(artist: String) {
        if (artist.isBlank()) return
        blockedArtists.block(artist)
        loadBlocked()
        // Sin esperar a la próxima actualización: lo que se ve en Inicio ya no lo trae.
        home.value?.let { home.value = it.musicOnly() }
        scope.launch { refreshSafely() }
    }

    private val bandit = Bandit(config.baseWeights, environment.random)
    private val home = MutableStateFlow<HomeRecommendations?>(null)
    private val topArtists = MutableStateFlow<List<String>>(emptyList())
    private val refreshLock = Mutex()
    private var lastRefreshMs = 0L
    private var playsSinceRefresh = 0

    /** Elegiste gustos nuevos u olvidaste tus datos: Inicio se rehace de cero en vez de cambiar poco a poco. */
    @Volatile private var startOver = false

    override fun observeHome(): Flow<HomeRecommendations> = home
        .onStart {
            val stale = environment.nowMs() - lastRefreshMs > STALE_AFTER.inWholeMilliseconds
            if (home.value == null || stale) scope.launch { refreshSafely() }
        }
        .filterNotNull()

    /** La próxima [refresh] la pidió el usuario deslizando en Inicio. */
    @Volatile private var manualNext = false

    /** Las candidatas en línea juntadas hasta ahora: de ellas salen las tandas que siguen sin esperar a internet. */
    @Volatile private var lastPool: RemotePool? = null

    /** Las próximas [UPCOMING_ROUNDS] Selecciones rápidas, ya armadas, con el brazo del bandido que las armó. */
    private val upcoming = ArrayDeque<Pair<String, Mix>>()

    /** Lo que mostró Selecciones rápidas en las últimas vueltas: no vuelve enseguida. */
    // Copia que se reemplaza entera (la escriben deslizar y la actualización, con refreshLock; la lee el armado de tandas
    // en segundo plano): antes se modificaba mientras el otro hilo la recorría.
    @Volatile private var recentlyShown: List<Set<TrackId>> = emptyList()

    private val upcomingLock = Mutex()

    /**
     * Deslizar en Inicio (pedido del dueño, 28/11): "más rápido y más canciones distintas", con al menos 3 actualizaciones
     * precargadas por delante. Sale la siguiente tanda ya armada (al instante) y en segundo plano se arma otra para
     * volver a tener [UPCOMING_ROUNDS]. Sin tandas listas (recién abierta, sin red), la actualización completa.
     */
    override suspend fun refreshNow() {
        if (!showNextRound()) {
            manualNext = true
            refresh()
        }
        scope.launch { refillUpcomingSafely() }
    }

    /**
     * Sin esperar a refreshLock: la actualización automática lo tiene tomado mientras consulta internet (segundos) y
     * deslizar en ese rato se quedaba esperando. Si esa actualización termina después, respeta esta tanda ([swipes]).
     */
    private suspend fun showNextRound(): Boolean {
        val current = home.value?.takeUnless { it.needsOnboarding || it.fromPhone } ?: return false
        loadBlocked()
        val next = upcomingLock.withLock {
            var found: Pair<String, Mix>? = null
            while (found == null && upcoming.isNotEmpty()) {
                val (arm, mix) = upcoming.removeFirst()
                found = mix.musicOnly().takeIf { it.items.size >= MIN_ROUND }?.let { arm to it }
            }
            found
        } ?: return false
        rememberShown(current.forYou)
        swipes++
        serve(next.first, listOf(next.second), environment.nowMs())
        home.value = (home.value ?: current).copy(forYou = next.second, provisional = false, upcoming = upcomingMixes())
        return true
    }

    /** Cuántas veces salió una tanda ya armada (deslizando). */
    @Volatile private var swipes = 0

    /** Lo que deja una actualización: si mientras tanto se deslizó, la tanda que se está viendo se queda. */
    private suspend fun settled(result: HomeRecommendations, swipesAtStart: Int): HomeRecommendations {
        val forYou = if (swipes != swipesAtStart) home.value?.forYou ?: result.forYou else result.forYou
        return result.copy(forYou = forYou, upcoming = upcomingMixes())
    }

    private suspend fun refillUpcomingSafely() {
        try {
            refillUpcoming()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") _: Exception,
        ) {
            // Sin tandas por delante, el próximo deslizar hace la actualización completa.
        }
    }

    /**
     * Completa las tandas por delante con las candidatas ya juntadas; si no alcanzan, pide más a internet con otras de
     * tus canciones como semilla (cada vez otras) y las suma.
     */
    private suspend fun refillUpcoming() {
        if (lastPool == null || upcomingLock.withLock { upcoming.size } >= UPCOMING_ROUNDS) return
        loader.load(environment.nowMs(), rebuildClusters = false).use { model ->
            repeat(MAX_POOL_FETCHES) {
                if (fillFromPool(model)) return@use
                if (!network.canStream.value) return@use
                val more = coroutineScope { remotePool(model, rotateSeeds = true) }
                if (more.isEmpty) return@use
                lastPool = lastPool?.plus(more) ?: more
            }
            fillFromPool(model)
        }
        home.value?.let { home.value = it.copy(upcoming = upcomingMixes()) }
    }

    /** Arma tandas sin canciones repetidas entre ellas ni con lo que se ve o se vio hace poco. true si ya hay suficientes. */
    private suspend fun fillFromPool(model: TasteModel): Boolean = upcomingLock.withLock {
        val pool = lastPool ?: return@withLock upcoming.size >= UPCOMING_ROUNDS
        val used = HashSet<TrackId>()
        recentlyShown.forEach(used::addAll)
        home.value?.forYou?.tracks?.mapTo(used) { it.id }
        upcoming.forEach { (_, mix) -> mix.tracks.mapTo(used) { it.id } }
        while (upcoming.size < UPCOMING_ROUNDS) {
            val round = nextRound(model, pool, used) ?: break
            upcoming.addLast(round)
            round.second.tracks.mapTo(used) { it.id }
        }
        upcoming.size >= UPCOMING_ROUNDS
    }

    /** Una tanda con lo que no está en [used]; null si ya no quedan candidatas para una de verdad. */
    private suspend fun nextRound(model: TasteModel, pool: RemotePool, used: Set<TrackId>): Pair<String, Mix>? {
        val affinity = pool.affinity.filterNot { it.track.id in used }
        if (affinity.size < config.mixSize / 2) return null
        val arm = bandit.choose(taste.banditArms())
        val exploration = pool.exploration.filterNot { it.track.id in used }
        val scores = iaRanking.scores(model, IaRanking.tracksOf(affinity, exploration))
        val builder = MixBuilder(model, bandit.arms.getValue(arm), config, externalOnly = true, ia = scores)
        return builder.forYou(affinity, exploration)
            ?.let { it.copy(items = it.items.filterNot { item -> item.track.id in used }) }
            ?.musicOnly()
            ?.takeIf { it.items.size >= MIN_ROUND }
            ?.let { arm to it }
    }

    /** El nombre real de tus canciones del teléfono, para que la IA las reconozca (unas cuantas por vez, con red). */
    private fun identifyLater(model: TasteModel, iaActive: Boolean) {
        if (iaActive && network.canStream.value) scope.launch { iaRanking.identifyHistory(model, IDENTIFY_PER_REFRESH) }
    }

    /** Puntajes de la IA para la tanda: lo de internet o, sin nada en línea, lo del teléfono (null = sin IA). */
    private suspend fun iaScores(model: TasteModel, pool: RemotePool) =
        iaRanking.scores(model, if (pool.isEmpty) model.candidates else IaRanking.tracksOf(pool.affinity, pool.exploration, pool.similar))

    private fun keepPool(pool: RemotePool) {
        if (!pool.isEmpty) lastPool = pool
    }

    private suspend fun upcomingMixes(): List<Mix> = upcomingLock.withLock { upcoming.map { it.second } }

    /** Guarda lo que se estaba viendo y devuelve todo lo de las últimas [SHOWN_ROUNDS] vueltas. */
    private fun rememberShown(showing: Mix?): Set<TrackId> {
        val shown = showing?.tracks?.mapTo(HashSet()) { it.id }
        val updated = (recentlyShown + listOfNotNull(shown)).takeLast(SHOWN_ROUNDS)
        recentlyShown = updated
        return updated.flatMapTo(HashSet()) { it }
    }

    override suspend fun refresh() = refreshLock.withLock {
        loadBlocked()
        val manual = manualNext.also { manualNext = false }
        val swipesAtStart = swipes
        val showing = home.value?.forYou
        val now = environment.nowMs()
        loader.load(now, rebuildClusters = true).use { model ->
            topArtists.value = model.topArtists(TOP_ARTISTS)
            val arm = bandit.choose(taste.banditArms())
            val weights = bandit.arms.getValue(arm)
            val needsOnboarding = !settings.settings.first().recommendations.onboardingDone && !model.hasProfile
            // Fuentes nuevas (mejores): lo guardado se armó con las viejas y se rehace de cero esta vez.
            val newSources = settings.settings.first().recommendations.mixSources < MIX_SOURCES
            // Al abrir la app, Inicio no espera a internet (cada fuente puede tardar segundos): lo último recomendado.
            if (home.value == null && network.canStream.value && !newSources) {
                MixBuilder(model, weights, config, externalOnly = true).lastServed()?.musicOnly()?.let { last ->
                    home.value = HomeRecommendations(forYou = last, needsOnboarding = needsOnboarding, provisional = true)
                }
            }
            // "Descubre con IA" se busca en el mapa mientras responden los catálogos (sin IA no hace nada).
            val aiFound = scope.async { iaRanking.discoveries(model, AI_DISCOVERIES) }
            val pool = remotePool(model, rotateSeeds = manual).also(::keepPool)
            val scores = iaScores(model, pool)
            if (newSources) startOver = true
            val previous = home.value?.takeUnless { it.needsOnboarding || startOver }?.forYou
            startOver = false
            val result = if (pool.isEmpty) {
                phoneHome(MixBuilder(model, weights, config, ia = scores), needsOnboarding)
            } else {
                val fresh = externalHome(MixBuilder(model, weights, config, externalOnly = true, ia = scores), pool, needsOnboarding)
                fresh.copy(forYou = nextForYou(model, manual, showing, previous, fresh.forYou))
            }.copy(aiDiscoveries = aiMix(model, aiFound.await())).musicOnly()
            val shown = listOfNotNull(result.forYou, result.similarTo, result.discoveries, result.aiDiscoveries) + result.clusterMixes
            serve(arm, shown, now)
            home.value = settled(result, swipesAtStart)
            if (newSources && !pool.isEmpty) settings.updateRecommendations { it.copy(mixSources = MIX_SOURCES) }
            lastRefreshMs = now
            playsSinceRefresh = 0
            // En segundo plano: el género de tus artistas sin etiqueta, para la próxima actualización.
            val untagged = model.artistsWithoutGenre(UNTAGGED_ARTISTS)
            // Las próximas actualizaciones, ya listas para cuando se deslice en Inicio.
            scope.launch { refillUpcomingSafely() }
            if (untagged.isNotEmpty()) scope.launch { learnGenresSafely(untagged) }
            identifyLater(model, iaActive = scores != null)
        }
    }

    /**
     * Selecciones rápidas nuevas. Si se deslizó para actualizar ([manual]), lo que no se estaba viendo ([showing]) va
     * primero, para ver algo distinto; si no, cambian poco a poco desde [previous].
     */
    private fun nextForYou(model: TasteModel, manual: Boolean, showing: Mix?, previous: Mix?, fresh: Mix?): Mix? = if (manual) {
        fresh?.unshownFirst(rememberShown(showing))
    } else {
        gradual(model, previous, fresh)
    }

    /** Las que no se habían mostrado primero, en su orden; las ya vistas al final. */
    private fun Mix.unshownFirst(shown: Set<TrackId>): Mix = copy(items = items.sortedBy { it.track.id in shown })

    /** Poco a poco: cambian 1 o 2 canciones y las demás se quedan en su lugar (GradualMix). */
    private fun gradual(model: TasteModel, previous: Mix?, fresh: Mix?): Mix? {
        val since = lastRefreshMs
        return GradualMix.blend(
            previous,
            fresh,
            usable = { item ->
                val track = item.track
                track.isRemote && track.id !in model.disliked && !model.phone.contains(track) && Recommendable.isMusic(track, config)
            },
            heard = { item -> (model.lastPlayed[item.track.id] ?: 0L) > since },
        )
    }

    override suspend fun radio(seed: Track): Mix = withModel { model, arm, weights ->
        val remote = if (network.canStream.value) {
            coroutineScope {
                val online = async { remoteForSeed(seed, Queries(model, this)) }
                // Las vecinas de la semilla en el mapa de la IA (mejora 5.2): la radio sale aunque internet no responda.
                val reason = RecommendationReason.SimilarTo(seed.title, seed.artist)
                val nearby =
                    async { fromMap(model, ia.near(listOf(iaRanking.named(seed)), RADIO_NEIGHBORS).orEmpty(), setOf(seed)) { reason } }
                val fromInternet = online.await()
                val ids = fromInternet.mapTo(HashSet()) { it.track.id }
                fromInternet + nearby.await().filterNot { it.track.id in ids }
            }
        } else {
            emptyList()
        }
        // Sin nada en línea (sin red o sin respuesta), el radio sigue con lo del teléfono.
        // La semilla también: así trae sus datos de audio del mapa para ordenar las transiciones (mejora B).
        val scores = iaRanking.scores(model, (if (remote.isEmpty()) model.candidates else IaRanking.tracksOf(remote)) + seed, extra = seed)
        MixBuilder(model, weights, config, externalOnly = remote.isNotEmpty(), ia = scores).radio(seed, remote).musicOnly()
            .also { serve(arm, listOf(it), model.nowMs) }
    }

    /**
     * Radio de un artista (mejora 5.2): sus canciones más escuchadas del mapa son las semillas (al final del historial de
     * la torre, con escalón 10) y las candidatas, sus vecinas en el mapa más lo que internet da para él y sus parecidos.
     * Como mucho 1 de cada 3 es suya. Sin IA queda lo de internet.
     */
    override suspend fun artistRadio(artist: String): Mix = withModel { model, arm, weights ->
        val empty = Mix("artist-radio-${artist.key()}", MixKind.ARTIST_RADIO, artist, emptyList())
        if (artist.isBlank() || !network.canStream.value) return@withModel empty
        val top = ia.artistTop(artist, ARTIST_SEEDS)
        val candidates = coroutineScope {
            val queries = Queries(model, this)
            val own = async { SeedList(RecommendationReason.Artist(artist), ARTIST_WEIGHT, queries.artist(artist)) }
            val related = async {
                guarded { similarArtists.similarTo(artist, RELATED_PER_ARTIST) }
                    .map { name ->
                        async { SeedList(RecommendationReason.RelatedArtist(name, artist), RELATED_WEIGHT, queries.artist(name)) }
                    }
                    .awaitAll()
            }
            val nearby = async {
                val songs = if (top.isEmpty()) emptyList() else ia.near(emptyList(), ARTIST_NEIGHBORS, rows = top.map { it.row }).orEmpty()
                fromMap(model, top + songs, emptySet()) { track ->
                    if (IaKeys.mainArtist(track.artist) == IaKeys.mainArtist(artist)) {
                        RecommendationReason.Artist(artist)
                    } else {
                        RecommendationReason.RelatedArtist(track.artist, artist)
                    }
                }
            }
            val online = CandidateFusion.fuse(listOf(own.await()) + related.await())
            val ids = online.mapTo(HashSet()) { it.track.id }
            online + nearby.await().filterNot { it.track.id in ids }
        }
        if (candidates.isEmpty()) return@withModel empty
        val seeds = top.mapIndexed { i, song -> IaPlay(song.asSeed(), model.nowMs + i * IaStations.STEP_10_MS, 0, song.row) }
        val scores = iaRanking.scores(model, IaRanking.tracksOf(candidates), extraPlays = seeds)
        val builder = MixBuilder(model, weights, config, externalOnly = true, ia = scores)
        val ranked = candidates.map(builder::scoreRemote).distinctBy { it.track.id }.sortedByDescending { it.score }
        val items = IaStations.artistShare(ranked.distinctBy { IaKeys.version(it.track.artist, it.track.title) }, artist)
            .take(config.mixSize)
        empty.copy(items = Ordering.limitArtistRuns(items, config.maxSameArtistInARow)).musicOnly()
            .also { serve(arm, listOf(it), model.nowMs) }
    }

    /**
     * "Sugerir canciones" (mejora 5.3): la playlist hace de historial (en su orden, escalón 10) y las candidatas son las
     * vecinas en el mapa de sus canciones; sin lo que ya tiene ni otras versiones, ni lo hecho con IA ni lo rechazado.
     * null si la IA no está o menos de 3 canciones de la playlist están en el mapa.
     */
    override suspend fun playlistSuggestions(name: String, tracks: List<Track>): Mix? = withModel { model, arm, _ ->
        val named = tracks.takeLast(IaStations.PLAYLIST_LOOKUP).map(iaRanking::named)
        val songs = ia.near(named, SUGGESTION_POOL, minSeeds = IaStations.MIN_PLAYLIST_IN_MAP) ?: return@withModel null
        val inPlaylist = tracks.mapTo(HashSet()) { it.id }
        val candidates = fromMap(model, IaStations.notInPlaylist(songs, named + tracks), tracks.toSet()) {
            RecommendationReason.AiDiscovery
        }
            .filterNot { it.track.id in inPlaylist }
        val scores = iaRanking.scoresFor(
            IaStations.playlistHistory(named, model.nowMs),
            candidates.map { it.track },
            model.nowMs,
            explainFrom = named.filter { it.id !in model.disliked },
        )
        val items = candidates.map { candidate ->
            val like = scores?.similarTo?.get(candidate.track.id)
            val reason = like?.let { RecommendationReason.SimilarTo(it.title, it.artist) } ?: RecommendationReason.AiDiscovery
            Recommendation(candidate.track, reason, scores?.of(candidate.track.id) ?: candidate.evidence)
        }.sortedByDescending { it.score }.take(SUGGESTIONS)
        Mix("suggestions-${name.key()}", MixKind.SUGGESTIONS, name, items).musicOnly().also { serve(arm, listOf(it), model.nowMs) }
    }

    /** Los idiomas de tu historial para las estaciones (mejora 5.4); null sin IA o con un modelo sin idiomas. */
    override suspend fun languageStations(): List<String>? =
        loader.load(environment.nowMs(), rebuildClusters = false).use { model -> ia.languages(iaRanking.history(model), model.nowMs) }

    override suspend fun allLanguages(): List<String> = ia.allLanguages()

    /** La estación de un idioma: lo que la IA calcula para ti, solo de ese idioma, sin instrumentales ni lo ya escuchado. */
    override suspend fun languageMix(code: String): Mix = withModel { model, arm, _ ->
        val empty = Mix("language-$code", MixKind.LANGUAGE, code, emptyList())
        if (!network.canStream.value) return@withModel empty
        val songs = ia.station(code, iaRanking.history(model), model.nowMs, LANGUAGE_MIX)
        val candidates = fromMap(model, songs, emptySet()) { RecommendationReason.AiDiscovery }.filter {
            model.lastPlayed[it.track.id] ==
                null
        }
        val scores = iaRanking.scores(model, candidates.map { it.track })
        // El orden ya es el de la IA (con la rareza); lo que saltaste en esta sesión baja (mejora C).
        val items = candidates.map { candidate ->
            val like = scores?.similarTo?.get(candidate.track.id)
            val reason = like?.let { RecommendationReason.SimilarTo(it.title, it.artist) } ?: RecommendationReason.AiDiscovery
            Recommendation(candidate.track, reason, candidate.evidence + model.sessionReaction.adjust(candidate.track.artist))
        }.sortedByDescending { it.score }
        empty.copy(items = Ordering.limitArtistRuns(items, config.maxSameArtistInARow)).musicOnly()
            .also { serve(arm, listOf(it), model.nowMs) }
    }

    /**
     * Canciones del mapa de la IA como candidatas: solo las que tienen su video de YouTube (suenan sin buscarlas), sin
     * versiones repetidas ni de [exclude], sin lo que ya tienes en el teléfono, rechazaste o no es una canción. La
     * evidencia baja con su lugar en la lista (la más cercana primero), por debajo de lo que sugiere la plataforma.
     */
    private suspend fun fromMap(
        model: TasteModel,
        songs: List<IaSong>,
        exclude: Set<Track>,
        reason: (Track) -> RecommendationReason,
    ): List<RemoteCandidate> {
        val excluded = exclude.mapTo(HashSet()) { IaKeys.version(it.artist, it.title) }
        val remote = songs.filter { IaKeys.version(it.artist, it.title) !in excluded }
            .distinctBy { IaKeys.version(it.artist, it.title) }
            .mapNotNull { it.toRemote() }
            .filter { track ->
                Recommendable.allows(track.title, 0, config, track.artist) && !model.phone.contains(track.title, track.artist) &&
                    !model.rejects(track.title, track.artist)
            }
        if (remote.isEmpty()) return emptyList()
        val tracks = guarded { catalog.save(remote) }.filter { it.id !in model.disliked }
        return tracks.mapIndexed { i, track -> RemoteCandidate(track, MAP_EVIDENCE * (1f - i.toFloat() / tracks.size), reason(track)) }
    }

    override suspend fun mood(mood: Mood): Mix = withModel { model, arm, weights ->
        val remote = if (network.canStream.value) {
            coroutineScope {
                val queries = Queries(model, this)
                Genres.forMood(mood).firstNotNullOfOrNull { genre ->
                    queries.genre(genre).takeIf { it.isNotEmpty() }
                        ?.let { tracks -> CandidateFusion.fuse(listOf(SeedList(RecommendationReason.Discovery(genre.name), 1f, tracks))) }
                }.orEmpty()
            }
        } else {
            emptyList()
        }
        val scores = iaRanking.scores(model, if (remote.isEmpty()) model.candidates else IaRanking.tracksOf(remote))
        MixBuilder(model, weights, config, externalOnly = remote.isNotEmpty(), ia = scores).mood(mood, remote).musicOnly()
            .also { serve(arm, listOf(it), model.nowMs) }
    }

    private suspend fun <T> withModel(block: suspend (TasteModel, String, RankWeights) -> T): T =
        loader.load(environment.nowMs(), rebuildClusters = false).also { loadBlocked() }.use { model ->
            val arm = bandit.choose(taste.banditArms())
            block(model, arm, bandit.arms.getValue(arm))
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
        startOver = true
        upcomingLock.withLock { upcoming.clear() }
        lastPool = null
        recentlyShown = emptyList()
        // Rehacer Inicio consulta varios catálogos en línea (segundos): va en segundo plano para que "Listo"
        // cierre la pantalla al instante en vez de quedarse cargando.
        scope.launch { refreshSafely() }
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
        startOver = true
        upcomingLock.withLock { upcoming.clear() }
        lastPool = null
        recentlyShown = emptyList()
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

    /** Selecciones rápidas, mixes, radio y estados de ánimo: nada de pódcasts, entrevistas ni audios hablados. */
    private fun Mix.musicOnly(): Mix =
        iaRanking.filter(copy(items = items.filter { Recommendable.isMusic(it.track, config) && !isBlocked(it.track.artist) }))

    /** "Bad Bunny, Jhay Cortez" está bloqueado si cualquiera de los dos lo está. */
    private fun isBlocked(artist: String): Boolean = blocked.isNotEmpty() && artist.artistKeys().any { it in blocked }

    private fun HomeRecommendations.musicOnly(): HomeRecommendations = copy(
        forYou = forYou?.musicOnly(),
        clusterMixes = clusterMixes.map { it.musicOnly() }.filter { it.items.isNotEmpty() },
        similarTo = similarTo?.musicOnly()?.takeIf { it.items.isNotEmpty() },
        discoveries = discoveries?.musicOnly()?.takeIf { it.items.isNotEmpty() },
        aiDiscoveries = aiDiscoveries?.musicOnly()?.takeIf { it.items.size >= MIN_ROUND },
    )

    /**
     * "Descubre con IA" con lo que la IA encontró: las que tienen su video de YouTube en el mapa suenan directo (sin
     * buscarlas); nada de lo que ya tienes, rechazaste o escuchaste.
     */
    private suspend fun aiMix(model: TasteModel, songs: List<IaSong>): Mix? {
        val remote = songs.mapNotNull { it.toRemote() }.filter { track ->
            Recommendable.allows(track.title, 0, config, track.artist) && !model.phone.contains(track.title, track.artist) &&
                !model.rejects(track.title, track.artist)
        }
        if (remote.size < MIN_ROUND) return null
        val tracks = guarded { catalog.save(remote) }.filter { it.id !in model.disliked && model.lastPlayed[it.id] == null }
        // Lo que saltaste en esta sesión baja al final (mejora C); el orden de la IA se mantiene entre las demás.
        val items = tracks.map { Recommendation(it, RecommendationReason.AiDiscovery, 1f + model.sessionReaction.adjust(it.artist)) }
            .sortedByDescending { it.score }
        return Mix(AI_MIX_ID, MixKind.AI_DISCOVERIES, "", items).takeIf { items.size >= MIN_ROUND }
    }

    private suspend fun serve(arm: String, mixes: List<Mix>, nowMs: Long) {
        val served = mixes.flatMap { it.items }.distinctBy { it.track.id }.map { ServedRecommendation(it.track.id, arm, it.reason, nowMs) }
        taste.recordServed(served)
    }

    /** Sin red o sin respuesta de los catálogos: mejor lo del teléfono que un Inicio vacío, y se avisa en pantalla. */
    private fun phoneHome(builder: MixBuilder, needsOnboarding: Boolean) = HomeRecommendations(
        forYou = builder.forYou(emptyList(), emptyList()),
        clusterMixes = personalMixes(builder.clusterMixes(), builder),
        similarTo = builder.similarTo(),
        discoveries = builder.discoveries(emptyList()),
        needsOnboarding = needsOnboarding,
        fromPhone = true,
    )

    /**
     * Como "Mixes para ti" de YouTube Music: Mi Supermix primero, luego un Mi mix por grupo de gusto (tus favoritas de
     * ese estilo intercaladas con nuevas) y Replay (lo que más repites).
     */
    private fun personalMixes(mixes: List<Mix>, builder: MixBuilder): List<Mix> {
        val mine = mixes.map { PersonalMixes.withFavorites(it, builder.model, config) }
        return listOfNotNull(PersonalMixes.supermix(mine, config)) + mine + listOfNotNull(PersonalMixes.replay(builder.model, config))
    }

    private fun externalHome(builder: MixBuilder, pool: RemotePool, needsOnboarding: Boolean): HomeRecommendations {
        val forYou = builder.forYou(pool.affinity, pool.exploration)
        val shown = forYou?.items.orEmpty().mapTo(HashSet()) { it.track.id }
        // Descubrir: géneros vecinos y artistas nuevos para ti, sin repetir lo que ya sale en "Para ti".
        val toDiscover = pool.exploration + pool.affinity.filter { it.reason is RecommendationReason.RelatedArtist }
        return HomeRecommendations(
            forYou = forYou,
            clusterMixes = personalMixes(builder.externalMixes(pool.affinity), builder),
            similarTo = pool.similarSeed?.let { builder.similarToExternal(it, pool.similar) },
            discoveries = builder.discoveries(toDiscover.filterNot { it.track.id in shown }.ifEmpty { toDiscover }),
            needsOnboarding = needsOnboarding,
        )
    }

    private class RemotePool(
        val affinity: List<RemoteCandidate>,
        val exploration: List<RemoteCandidate>,
        val similarSeed: Track?,
        val similar: List<RemoteCandidate>,
    ) {
        val isEmpty: Boolean get() = affinity.isEmpty() && exploration.isEmpty() && similar.isEmpty()

        /** Suma candidatas nuevas sin repetir ninguna. */
        operator fun plus(other: RemotePool) = RemotePool(
            (affinity + other.affinity).distinctBy { it.track.id },
            (exploration + other.exploration).distinctBy { it.track.id },
            similarSeed,
            similar,
        )

        companion object {
            val EMPTY = RemotePool(emptyList(), emptyList(), null, emptyList())
        }
    }

    /**
     * En línea, de más a menos confianza: lo que la plataforma sugiere después de tus canciones, tus artistas (con los de
     * cada grupo de gusto), los parientes de tus favoritos y tus géneros; la exploración, de géneros vecinos. Cada
     * consulta tiene tiempo límite y las que fallan se omiten. Con datos móviles se hacen menos. Con [rotateSeeds], otras
     * de tus favoritas como semilla (si no, siempre salían las mismas radios).
     */

    private suspend fun remotePool(model: TasteModel, rotateSeeds: Boolean = false): RemotePool = coroutineScope {
        if (!network.canStream.value) return@coroutineScope RemotePool.EMPTY
        val metered = network.isMetered.value
        val artistBudget = if (metered) (config.seedArtists / 2).coerceAtLeast(1) else config.seedArtists
        val artists = (
            model.seeds.filter { it.kind == TasteSeed.Kind.ARTIST }.map { it.value } +
                // El favorito de cada género que escuchas y de cada grupo de gusto, para que cada mix tenga de dónde
                // sacar canciones (los de género primero: así también se buscan sus artistas parecidos).
                model.genreGroups().take(config.maxClusterMixes).mapNotNull { it.artists.firstOrNull() } +
                model.clusterArtists.values.mapNotNull { it.firstOrNull() } +
                model.sampleArtists(artistBudget, environment.random)
            ).distinctBy { it.key() }.take(artistBudget)
        val genres = (model.topGenres(TOP_GENRES)).ifEmpty { listOf(ExploreGenre.POP) }
        val neighbors = genres.flatMap(Genres::neighbors).distinct().filterNot { it in genres }
        val explore = (neighbors.ifEmpty { ExploreGenre.entries - genres.toSet() }).shuffled(environment.random).take(EXPLORE_GENRES)
        val seedCount = if (metered) METERED_SEED_TRACKS else config.seedTracks
        val seedTracks = if (rotateSeeds) model.seedTracks(seedCount, environment.random) else model.seedTracks(seedCount)
        val similarSeed = model.similarSeed()
        val queries = Queries(model, this)

        val following = seedTracks.map { seed ->
            async { SeedList(RecommendationReason.SimilarTo(seed.title, seed.artist), FOLLOWING_WEIGHT, queries.following(seed)) }
        }
        val byArtist = artists.map { artist ->
            async { SeedList(reasonForArtist(model, artist), ARTIST_WEIGHT * artistConfidence(model, artist), queries.artist(artist)) }
        }
        val related = artists.take(RELATED_SOURCES).map { artist -> async { relatedTo(model, artist, queries) } }
        val byGenre = genres.map { genre ->
            async { SeedList(RecommendationReason.Popular, GENRE_WEIGHT, queries.genre(genre)) }
        }
        val exploring = explore.map { genre ->
            async { SeedList(RecommendationReason.Discovery(genre.name), GENRE_WEIGHT, queries.genre(genre)) }
        }
        val forSimilar = async { similarSeed?.let { remoteForSeed(it, queries) }.orEmpty() }
        val radios = following.awaitAll()
        // Con las radios de YouTube Music de tus favoritas llenas, ellas arman Selecciones rápidas: los "populares del
        // género" (catálogos libres incluidos) traían canciones desconocidas sin relación y quedan solo de respaldo.
        val genreLists = if (radios.sumOf { it.tracks.size } >= RADIO_POOL) {
            byGenre.forEach { it.cancel() }
            emptyList()
        } else {
            byGenre.awaitAll()
        }
        val affinity = CandidateFusion.fuse(radios + byArtist.awaitAll() + related.awaitAll().flatten() + genreLists)
        RemotePool(affinity, CandidateFusion.fuse(exploring.awaitAll()), similarSeed, forSimilar.await())
    }

    /** Tus favoritos pesan más; un artista elegido en el primer uso o sin historial pesa lo mismo que uno medio. */
    private fun artistConfidence(model: TasteModel, artist: String): Float =
        ARTIST_BASE_CONFIDENCE + (1f - ARTIST_BASE_CONFIDENCE) * model.artistAffinity(artist).coerceAtLeast(0f)

    /** Artistas que la gente escucha junto a [artist] (ListenBrainz) y que todavía no están en tu perfil. */
    private suspend fun relatedTo(model: TasteModel, artist: String, queries: Queries): List<SeedList> = coroutineScope {
        val known = model.artistWeights.keys
        val weight = RELATED_WEIGHT * artistConfidence(model, artist)
        guarded { similarArtists.similarTo(artist, RELATED_PER_ARTIST + known.size) }
            .filterNot { it.key() in known }
            .take(RELATED_PER_ARTIST)
            .map { name -> async { SeedList(RecommendationReason.RelatedArtist(name, artist), weight, queries.artist(name)) } }
            .awaitAll()
    }

    private fun reasonForArtist(model: TasteModel, artist: String): RecommendationReason =
        if (model.seeds.any { it.kind == TasteSeed.Kind.ARTIST && it.value.key() == artist.key() }) {
            RecommendationReason.Seed(artist)
        } else {
            RecommendationReason.Artist(artist)
        }

    /** Radio y "Similar a…": qué sigue después de la canción, y música de su artista, de sus parientes y de su género. */
    private suspend fun remoteForSeed(seed: Track, queries: Queries): List<RemoteCandidate> = coroutineScope {
        val reason = RecommendationReason.SimilarTo(seed.title, seed.artist)
        val next = async { queries.following(seed) }
        val byArtist = async { seed.artist.takeIf { it.isNotBlank() }?.let { queries.artist(it) }.orEmpty() }
        val byGenre = async { Genres.classify(seed.genre)?.let { queries.genre(it) }.orEmpty() }
        val byRelated = async {
            val names = seed.artist.takeIf { it.isNotBlank() }
                ?.let { guarded { similarArtists.similarTo(it, RELATED_PER_ARTIST) } }
                .orEmpty()
            names.map { name -> async { queries.artist(name) } }.awaitAll().flatten()
        }
        val seedKey = SongIdentity.key(seed)
        val following = next.await()
        // Con la radio de YouTube Music completa, ella manda (es lo que suena "parecido"): se suman las del mismo artista
        // con menos peso y no se rellena con artistas "similares" ni con el género, que traían canciones sin relación.
        val lists = if (following.size >= RADIO_BACKBONE) {
            byRelated.cancel()
            byGenre.cancel()
            listOf(SeedList(reason, FOLLOWING_WEIGHT, following), SeedList(reason, ARTIST_WITH_RADIO_WEIGHT, byArtist.await()))
        } else {
            listOf(
                SeedList(reason, FOLLOWING_WEIGHT, following),
                SeedList(reason, ARTIST_WEIGHT, byArtist.await()),
                SeedList(reason, RELATED_WEIGHT, byRelated.await()),
                SeedList(reason, GENRE_WEIGHT, byGenre.await()),
            )
        }
        CandidateFusion.fuse(lists).filter { it.track.id != seed.id && SongIdentity.key(it.track) != seedKey }
    }

    /**
     * Las consultas de una actualización: cada una se hace una sola vez aunque varias listas la pidan (tu artista favorito
     * puede ser también el de la canción semilla), y solo se guarda lo que se puede recomendar.
     */
    private inner class Queries(private val model: TasteModel, private val scope: CoroutineScope) {
        private val done = ConcurrentHashMap<String, Deferred<List<Track>>>()

        private suspend fun once(key: String, query: suspend () -> List<RemoteTrack>): List<Track> =
            done.computeIfAbsent(key) { scope.async { guarded { save(query()) } } }.await()

        /** Lo que las plataformas sugieren después de [seed]. También sirve una de tu teléfono: se busca por su nombre. */
        suspend fun following(seed: Track): List<Track> = once("next:${seed.id.value}") {
            coroutineScope {
                relatedTracks
                    .map { source -> async { guarded { source.relatedTo(seed, config.remoteCandidatesPerQuery) } } }
                    .awaitAll()
                    .flatten()
            }
        }

        /** "Bruno Mars", "BrunoMarsVEVO" y "Bruno Mars - Topic" dan "brunomars"; "A, B feat. C" da cada uno. */
        private fun personNames(artist: String): Set<String> = SongIdentity.artists(artist).mapTo(HashSet()) { it.replace(" ", "") }

        /** Resultados de una búsqueda por nombre de artista (todas las fuentes activas). */
        suspend fun artist(artist: String): List<Track> = once("artist:${artist.key()}") {
            val results = catalog.search(artist).bySource.values.flatten()
            // Solo las de ese artista: si la búsqueda no trae ninguna suya, lo demás es de otros (no "parecido"). Por
            // nombre completo de cada persona, no "contiene": con "GENIAL" entraban "Grupo Genial Del Amor" y "Banda La
            // Genial" (prueba del 28/11).
            val wanted = personNames(artist)
            val byArtist = results.filter { track -> personNames(track.artist).any { it in wanted } }
            // Siempre el artista original: si está en YouTube Music, una cuenta sin verificar con su nombre (en Audius,
            // "Bad Bunny" era @BadBunnye) no es él.
            if (byArtist.any { it.source == TrackSource.YOUTUBE }) byArtist.filter { it.official != false } else byArtist
        }

        suspend fun genre(genre: ExploreGenre): List<Track> = once("genre:${genre.name}") {
            val available = catalog.availableSources.first()
            // Sin género equivalente en Audius, su lista sería la general (cualquier cosa): ahí solo Jamendo.
            val sources = available.filter { (it == TrackSource.AUDIUS && genre.audiusGenre != null) || it == TrackSource.JAMENDO }
            val trending = sources.flatMap { source -> guarded { catalog.trending(source, genre) } }
            // YouTube no tiene tendencias por género: se busca.
            val searched = if (TrackSource.YOUTUBE in available) {
                guarded { catalog.search(Genres.searchQuery(genre)).bySource[TrackSource.YOUTUBE].orEmpty() }
            } else {
                emptyList()
            }
            trending + searched
        }

        /** Ni lo que ya tienes, ni lo que rechazaste, ni lo que no es una canción. */
        private suspend fun save(tracks: List<RemoteTrack>): List<Track> {
            val wanted = tracks.filter { track ->
                Recommendable.allows(track.title, track.durationMs, config, track.artist) &&
                    !model.phone.contains(track.title, track.artist) &&
                    !model.rejects(track.title, track.artist)
            }.take(config.remoteCandidatesPerQuery)
            return if (wanted.isEmpty()) emptyList() else catalog.save(wanted).filterNot { it.id in model.disliked }
        }
    }

    private suspend fun learnGenresSafely(artists: List<String>) {
        try {
            loader.learnGenres(artists)
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Sin red o el archivo no se pudo escribir: se intenta en la próxima actualización.
            @Suppress("TooGenericExceptionCaught") _: Exception,
        ) {
            Unit
        }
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

        /** Sube cuando cambian las fuentes de los mixes (1: radio de YouTube Music en vez de los "relacionados"). */
        const val MIX_SOURCES = 1
        val REMOTE_TIMEOUT = 8.seconds
        const val TOP_ARTISTS = 10
        const val TOP_GENRES = 2

        /** De cuántos de tus artistas sin género se toman los que todavía no se preguntaron. */
        const val UNTAGGED_ARTISTS = 40
        const val EXPLORE_GENRES = 2
        const val SKIP_FRACTION = 0.5f

        /** De tus artistas top, para cuántos se piden similares, y cuántos similares por artista. */
        const val RELATED_SOURCES = 2
        const val RELATED_PER_ARTIST = 3

        /** Antes 5: con tan pocas escuchas Inicio seguía cada cambio de humor en vez de tu gusto. */
        const val REFRESH_EVERY_PLAYS = 10

        /** Cuánto se confía en cada tipo de consulta al fusionarlas. */
        const val FOLLOWING_WEIGHT = 1.2f

        /** Canciones de las radios de tus favoritas con las que ya no hace falta rellenar con el género. */
        const val RADIO_POOL = 40

        /** Con datos móviles, menos radios (cada una es una consulta). */
        const val METERED_SEED_TRACKS = 2

        /** Canciones de la radio de YouTube Music con las que ella sola arma el mix. */
        const val RADIO_BACKBONE = 10

        /** Actualizaciones de Selecciones rápidas listas por delante (pedido del dueño: "mínimo 3"). */
        const val UPCOMING_ROUNDS = 3

        /** Vueltas de "deslizar en Inicio" cuyas canciones no se repiten (con 3, a la 7.ª volvían las del principio). */
        const val SHOWN_ROUNDS = 10

        /** Una tanda con menos canciones que esto (una columna de Selecciones rápidas) no vale: se piden más candidatas. */
        const val MIN_ROUND = 4

        /** Canciones de "Descubre con IA". */
        const val AI_DISCOVERIES = 20

        /** Canciones del teléfono que se identifican en internet por actualización de Inicio. */
        const val IDENTIFY_PER_REFRESH = 40
        const val AI_MIX_ID = "ai_discoveries"

        /** Vecinas del mapa que se suman a la radio de una canción, y a la de un artista (mejora 5.2). */
        const val RADIO_NEIGHBORS = 100
        const val ARTIST_NEIGHBORS = 100

        /** Las más escuchadas de un artista que hacen de semilla de su radio. */
        const val ARTIST_SEEDS = 5

        /** Una vecina del mapa pesa como mucho esto (lo primero de la radio de YouTube Music llega a 1). */
        const val MAP_EVIDENCE = 0.6f

        /** "Sugerir canciones": vecinas que se buscan y sugerencias que se muestran (mejora 5.3). */
        const val SUGGESTION_POOL = 60
        const val SUGGESTIONS = 20

        /** Canciones de una estación por idioma (mejora 5.4). */
        const val LANGUAGE_MIX = 30

        /** Cuántas veces se piden candidatas nuevas a internet para completar las tandas. */
        const val MAX_POOL_FETCHES = 2

        /** Con la radio completa, las del mismo artista acompañan sin ganarle a lo que la radio pone primero. */
        const val ARTIST_WITH_RADIO_WEIGHT = 0.5f
        const val ARTIST_WEIGHT = 1f
        const val RELATED_WEIGHT = 0.7f
        const val GENRE_WEIGHT = 0.35f
        const val ARTIST_BASE_CONFIDENCE = 0.5f
    }
}
