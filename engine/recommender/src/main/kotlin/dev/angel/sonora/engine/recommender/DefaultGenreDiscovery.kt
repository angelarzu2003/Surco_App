package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.GenreDiscovery
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.domain.streaming.RelatedTracksSource
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lo del mismo género que la cola, en línea:
 * - Lo principal: lo que YouTube relaciona con canciones de la cola ("a continuación"). Es lo que mejor sigue un
 *   estilo de nicho (anime, J-Pop, K-Pop, vocaloid…) que no tiene género en Explorar ni datos en ListenBrainz. Cada
 *   página parte de otras canciones de la cola, así que al bajar cambia sin salirse del estilo.
 * - Los artistas parecidos a los de la cola (ListenBrainz), solo con canciones de esos artistas.
 * - Una búsqueda del género solo si las etiquetas dicen claramente uno de Explorar (y no uno de nicho: "J-Pop" no es
 *   "pop hits"; antes eso traía pop cualquiera a una lista de anime).
 */
@Singleton
class DefaultGenreDiscovery @Inject internal constructor(
    private val catalog: OnlineCatalog,
    private val similarArtists: SimilarArtistsSource,
    private val relatedTracks: Set<@JvmSuppressWildcards RelatedTracksSource>,
    private val config: RecommenderConfig,
) : GenreDiscovery {

    private val relatedCache = ConcurrentHashMap<String, List<String>>()

    override suspend fun page(seeds: List<Track>, page: Int, popular: Boolean): List<Track> {
        if (seeds.isEmpty()) return emptyList()
        val genre = dominantGenre(seeds)
        val found = (if (popular) popularPage(seeds, genre, page) else randomPage(seeds, genre, page)) ?: return emptyList()
        val known = seeds.mapTo(HashSet()) { SongIdentity.key(it) }
        val wanted = found
            .filter { Recommendable.allows(it.title, it.durationMs, config, it.artist) }
            .filterNot { SongIdentity.key(it.title, it.artist) in known }
            .distinctBy { SongIdentity.key(it.title, it.artist) }
            // Las populares van en el orden de la plataforma (lo más escuchado primero); las otras, mezcladas.
            .let { if (popular) it else it.shuffled(Random(page)) }
        return if (wanted.isEmpty()) emptyList() else guarded { catalog.save(wanted) }.filter { it.isRemote }
    }

    /**
     * "Música conocida": los primeros resultados (los más escuchados) de los artistas de la cola, de sus parecidos y,
     * con un género claro, de sus éxitos. null = ya no hay más.
     */
    private suspend fun popularPage(seeds: List<Track>, genre: ExploreGenre?, page: Int): List<RemoteTrack>? {
        val artists = topArtists(seeds)
        val related = relatedArtists(artists)
        val genreQueries = genre?.let { g -> HIT_VARIANTS.map { Query.Genre("${Genres.searchQuery(g)} $it".trim()) } }.orEmpty()
        val queries = interleave((artists + related).map { Query.Artist(it) }, genreQueries)
            .drop(page * POPULAR_QUERIES_PER_PAGE)
            .take(POPULAR_QUERIES_PER_PAGE)
        if (queries.isEmpty()) return null
        return coroutineScope {
            queries.map { query -> async { guarded { strict(query).take(if (query is Query.Artist) TOP_HITS else GENRE_HITS) } } }
                .awaitAll()
                .flatten()
        }
    }

    /**
     * "Por descubrir": lo que la plataforma relaciona con otras canciones de la cola en cada página, más canciones
     * menos conocidas de artistas parecidos (sin sus primeros éxitos, que van en "Música conocida"). null = ya no hay más.
     */
    private suspend fun randomPage(seeds: List<Track>, genre: ExploreGenre?, page: Int): List<RemoteTrack>? {
        val starts = seedsForPage(seeds, page)
        val queries = plan(seeds, genre).drop(page * QUERIES_PER_PAGE).take(QUERIES_PER_PAGE)
        val trending = if (page == 0 && genre != null) trendingFor(genre) else emptyList()
        if (starts.isEmpty() && queries.isEmpty() && trending.isEmpty()) return null
        return coroutineScope {
            val related = starts.map { seed -> async { relatedOf(seed) } }
            val deepCuts = queries.map { query ->
                async { guarded { strict(query).let { if (query is Query.Artist) it.drop(TOP_HITS) else it } } }
            }
            related.awaitAll().flatten() + deepCuts.awaitAll().flatten() + trending
        }
    }

    private suspend fun relatedArtists(artists: List<String>): List<String> =
        coroutineScope { artists.map { artist -> async { relatedTo(artist) } }.awaitAll() }
            .flatten()
            .distinct()
            .filterNot { SongIdentity.artist(it) in artists }

    /**
     * Solo lo que de verdad es de ese género o artista: Audius e Internet Archive buscan por palabras sueltas ("rock
     * hits" trae un chiptune), así que una búsqueda de género se queda con YouTube Music (busca canciones), y una de
     * artista, con las canciones de ese artista.
     */
    private suspend fun strict(query: Query): List<RemoteTrack> {
        val results = catalog.search(query.text).bySource
        return when (query) {
            is Query.Genre -> results[TrackSource.YOUTUBE].orEmpty()
            is Query.Artist -> results.values.flatten().filter { SongIdentity.artist(query.name) in SongIdentity.artists(it.artist) }
        }
    }

    /** Lo que la plataforma sugiere después de [seed] (todas las fuentes que haya; hoy, YouTube). */
    private suspend fun relatedOf(seed: Track): List<RemoteTrack> =
        relatedTracks.flatMap { source -> guarded { source.relatedTo(seed, RELATED_TRACKS) } }

    /** Búsquedas en orden: el género (con variantes) intercalado con los artistas parecidos. */
    private suspend fun plan(seeds: List<Track>, genre: ExploreGenre?): List<Query> {
        val artists = topArtists(seeds)
        val related = relatedArtists(artists)
        val genreQueries = genre?.let { g -> VARIANTS.map { Query.Genre("${Genres.searchQuery(g)} $it".trim()) } }.orEmpty()
        return interleave(genreQueries, related.ifEmpty { artists }.map { Query.Artist(it) })
    }

    internal sealed interface Query {
        val text: String

        data class Genre(override val text: String) : Query

        data class Artist(val name: String) : Query {
            override val text: String get() = name
        }
    }

    private suspend fun relatedTo(artist: String): List<String> = relatedCache[artist] ?: guarded {
        similarArtists.similarTo(artist, RELATED_PER_ARTIST)
    }.also { if (it.isNotEmpty()) relatedCache[artist] = it }

    private suspend fun trendingFor(genre: ExploreGenre): List<RemoteTrack> {
        val available = guarded { catalog.availableSources.first().toList() }
        // Solo Jamendo: sus tendencias por género sí son de ese género; las de Audius mezclan de todo (y hasta radio).
        val sources = available.filter { it == TrackSource.JAMENDO }
        return sources.flatMap { source -> guarded { catalog.trending(source, genre) } }
    }

    private suspend fun <T> guarded(block: suspend () -> List<T>): List<T> = try {
        withTimeoutOrNull(QUERY_TIMEOUT_MS) { block() }.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Una fuente caída no impide mostrar lo de las demás.
        @Suppress("TooGenericExceptionCaught") _: Exception,
    ) {
        emptyList()
    }

    internal companion object {
        const val QUERIES_PER_PAGE = 1
        const val POPULAR_QUERIES_PER_PAGE = 3

        /** Cuántas de cada artista cuentan como "sus éxitos" (los primeros resultados de la plataforma). */
        const val TOP_HITS = 4
        const val GENRE_HITS = 10

        private val HIT_VARIANTS = listOf("", "top", "greatest hits")
        const val SEEDS_PER_PAGE = 2
        const val RELATED_TRACKS = 15
        const val SEED_ARTISTS = 4
        const val RELATED_PER_ARTIST = 8
        const val QUERY_TIMEOUT_MS = 12_000L
        private const val MAJORITY_NUM = 2
        private const val MAJORITY_DEN = 5

        /** Para que cada página de un mismo género traiga canciones distintas. */
        private val VARIANTS = listOf("", "mix", "best songs", "new", "classics", "deep cuts", "playlist", "favorites")

        /** Los artistas que más se repiten en la cola (en minúsculas). */
        fun topArtists(seeds: List<Track>): List<String> = seeds
            .flatMap { track -> SongIdentity.artists(track.artist).ifEmpty { setOf(track.artist.lowercase().trim()) } }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(SEED_ARTISTS)

        /** Estilos sin género equivalente en Explorar: buscarlos como "pop" o "rock" trae otra cosa. */
        private val NICHE = Regex(
            "(anime|anisong|j-?pop|j-?rock|k-?pop|c-?pop|vocaloid|city ?pop|enka|idol|soundtrack|ost|game|videojuego|" +
                "corrido|banda|norte[nñ]o|mariachi|ranchera|grupero|gospel|cristian|worship|infantil|children)",
            RegexOption.IGNORE_CASE,
        )

        /**
         * Las canciones de la cola de donde sale cada página (un orden fijo por cola, distinto en cada página); vacío
         * cuando ya se usaron todas.
         */
        fun seedsForPage(seeds: List<Track>, page: Int): List<Track> {
            val order = seeds.distinctBy { it.id }.shuffled(Random(seeds.size))
            return order.drop(page * SEEDS_PER_PAGE).take(SEEDS_PER_PAGE)
        }

        /** El género que más se repite entre las etiquetas; null si no llega al 40 % o si son de un estilo de nicho. */
        fun dominantGenre(seeds: List<Track>): ExploreGenre? {
            val tagged = seeds.mapNotNull { it.genre?.takeIf(String::isNotBlank) }
            if (tagged.isEmpty() || tagged.count { NICHE.containsMatchIn(it) } * MAJORITY_DEN >= tagged.size * MAJORITY_NUM) return null
            val classified = tagged.filterNot { NICHE.containsMatchIn(it) }.mapNotNull { Genres.classify(it) }
            if (classified.isEmpty()) return null
            val (genre, count) = classified.groupingBy { it }.eachCount().maxBy { it.value }
            return genre.takeIf { count * MAJORITY_DEN >= classified.size * MAJORITY_NUM }
        }

        fun <T> interleave(a: List<T>, b: List<T>): List<T> = buildList {
            for (i in 0 until maxOf(a.size, b.size)) {
                a.getOrNull(i)?.let(::add)
                b.getOrNull(i)?.let(::add)
            }
        }
    }
}
