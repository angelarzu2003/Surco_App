package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.GenreDiscovery
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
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
 * - El género sale de las etiquetas de las canciones (el que más se repite). Con género, cada página trae una búsqueda
 *   de ese género en YouTube Music (y la primera, las tendencias de Jamendo para ese género).
 * - Siempre se suman los artistas parecidos a los de la cola (ListenBrainz): tocan lo mismo aunque las canciones no
 *   tengan etiqueta de género (pasa con casi todo lo de YouTube).
 * Cada página usa consultas nuevas, así que al bajar va cambiando sin salirse del género.
 */
@Singleton
class DefaultGenreDiscovery @Inject internal constructor(
    private val catalog: OnlineCatalog,
    private val similarArtists: SimilarArtistsSource,
    private val config: RecommenderConfig,
) : GenreDiscovery {

    private val relatedCache = ConcurrentHashMap<String, List<String>>()

    override suspend fun page(seeds: List<Track>, page: Int): List<Track> {
        if (seeds.isEmpty()) return emptyList()
        val genre = dominantGenre(seeds)
        val queries = plan(seeds, genre).drop(page * QUERIES_PER_PAGE).take(QUERIES_PER_PAGE)
        val trending = if (page == 0 && genre != null) trendingFor(genre) else emptyList()
        if (queries.isEmpty() && trending.isEmpty()) return emptyList()
        val searched = coroutineScope {
            queries.map { query -> async { guarded { strict(query) } } }.awaitAll().flatten()
        }
        val known = seeds.mapTo(HashSet()) { SongIdentity.key(it) }
        val wanted = (searched + trending)
            .filter { Recommendable.allows(it.title, it.durationMs, config, it.artist) }
            .filterNot { SongIdentity.key(it.title, it.artist) in known }
            .distinctBy { SongIdentity.key(it.title, it.artist) }
            .shuffled(Random(page))
        return if (wanted.isEmpty()) emptyList() else guarded { catalog.save(wanted) }.filter { it.isRemote }
    }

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

    /** Búsquedas en orden: el género (con variantes) intercalado con los artistas parecidos. */
    private suspend fun plan(seeds: List<Track>, genre: ExploreGenre?): List<Query> {
        val artists = topArtists(seeds)
        val related = coroutineScope { artists.map { artist -> async { relatedTo(artist) } }.awaitAll() }
            .flatten()
            .distinct()
            .filterNot { SongIdentity.artist(it) in artists }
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
        const val QUERIES_PER_PAGE = 2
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

        /** El género que más se repite entre las etiquetas; null si no llega al 40 % de las que lo dicen. */
        fun dominantGenre(seeds: List<Track>): ExploreGenre? {
            val classified = seeds.mapNotNull { Genres.classify(it.genre) }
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
