package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.GenreDiscovery
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.domain.streaming.PopularTracksSource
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
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lo del mismo estilo que la cola, en línea:
 * - "Música popular": lo más escuchado (millones de reproducciones) del género o estilo de la cola, de sus artistas y
 *   de artistas parecidos, de más a menos vistas, como "Lo más popular" de YouTube Music.
 * - "Por descubrir": lo que YouTube relaciona con canciones de la cola ("a continuación") y canciones menos conocidas
 *   de artistas parecidos, pero solo lo cercano ([closest]): lo que YouTube pone al principio, lo que sale de varias
 *   canciones de la cola o es de un artista de la cola o parecido. Lo demás (lo que YouTube pone al final, que ya se
 *   va a otro estilo) se descarta. Sin búsquedas genéricas del género ni tendencias, que traían cosas lejanas.
 */
@Singleton
class DefaultGenreDiscovery @Inject internal constructor(
    private val catalog: OnlineCatalog,
    private val similarArtists: SimilarArtistsSource,
    private val relatedTracks: Set<@JvmSuppressWildcards RelatedTracksSource>,
    private val popularTracks: Set<@JvmSuppressWildcards PopularTracksSource>,
    private val config: RecommenderConfig,
    private val genreFill: ArtistGenreFill,
) : GenreDiscovery {

    private val relatedCache = ConcurrentHashMap<String, List<String>>()

    override suspend fun page(seeds: List<Track>, page: Int, popular: Boolean): List<Track> {
        if (seeds.isEmpty()) return emptyList()
        // Las canciones de la cola sin etiqueta toman el género de su artista (para saber el género de la cola).
        @Suppress("NAME_SHADOWING")
        val seeds = genreFill.fill(seeds)
        val found = (if (popular) popularPage(seeds, dominantGenre(seeds), page) else randomPage(seeds, page)) ?: return emptyList()
        val known = seeds.mapTo(HashSet()) { SongIdentity.key(it) }
        // Cada página ya viene en su orden: las populares de más a menos vistas; las otras, de la más a la menos cercana.
        val wanted = found
            .filter { Recommendable.allows(it.title, it.durationMs, config, it.artist) }
            .filterNot { SongIdentity.key(it.title, it.artist) in known }
            .distinctBy { SongIdentity.key(it.title, it.artist) }
        return if (wanted.isEmpty()) emptyList() else guarded { catalog.save(wanted) }.filter { it.isRemote }
    }

    /**
     * "Música popular": lo más escuchado del género (o del estilo de nicho: anime, J-Pop…) intercalado con los éxitos de
     * los artistas de la cola y de sus parecidos. Se queda con lo que pasa del millón de reproducciones; si casi nada
     * llega (un estilo pequeño), con lo que pasa de [MIN_POPULAR_VIEWS]. null = ya no hay más.
     */
    private suspend fun popularPage(seeds: List<Track>, genre: ExploreGenre?, page: Int): List<RemoteTrack>? {
        val artists = topArtists(seeds)
        val related = relatedArtists(artists)
        val style = genre?.let { Genres.searchQuery(it) } ?: nicheStyle(seeds)
        val styleQueries = style?.let { s -> HIT_VARIANTS.map { Query.Genre("$s $it".trim()) } }.orEmpty()
        val queries = interleave(styleQueries, (artists + related).map { Query.Artist(it) })
            .drop(page * POPULAR_QUERIES_PER_PAGE)
            .take(POPULAR_QUERIES_PER_PAGE)
        if (queries.isEmpty()) return null
        val found = coroutineScope { queries.map { query -> async { mostPlayed(query) } }.awaitAll().flatten() }
        return mostViewed(found)
    }

    /** Lo más escuchado de una búsqueda con sus vistas; sin una fuente que las dé, los primeros resultados. */
    private suspend fun mostPlayed(query: Query): List<RemoteTrack> {
        val ranked = popularTracks.flatMap { source -> guarded { source.popular(query.text, POPULAR_PER_QUERY) } }
            .filter { query !is Query.Artist || query.matches(it) }
        return ranked.ifEmpty { guarded { strict(query) } }.take(if (query is Query.Artist) TOP_HITS else GENRE_HITS)
    }

    /** "Por descubrir": lo cercano a la cola ([closest]). null = ya no hay más. */
    private suspend fun randomPage(seeds: List<Track>, page: Int): List<RemoteTrack>? {
        val starts = seedsForPage(seeds, page)
        val artists = topArtists(seeds)
        val similar = relatedArtists(artists)
        val deepCutArtists = similar.ifEmpty { artists }.drop(page * QUERIES_PER_PAGE).take(QUERIES_PER_PAGE)
        if (starts.isEmpty() && deepCutArtists.isEmpty()) return null
        return coroutineScope {
            val related = starts.map { seed -> async { relatedOf(seed) } }
            // Sin sus primeros éxitos, que van en "Música popular".
            val deepCuts = deepCutArtists.map { name -> async { guarded { strict(Query.Artist(name)).drop(TOP_HITS) } } }
            val near = artists.toSet() + similar.map { SongIdentity.artist(it) }
            closest(related.awaitAll(), deepCuts.awaitAll().flatten(), near, Random(page + seeds.size))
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
            is Query.Artist -> results.values.flatten().filter { query.matches(it) }
        }
    }

    /** Lo que la plataforma sugiere después de [seed] (todas las fuentes que haya; hoy, YouTube). */
    private suspend fun relatedOf(seed: Track): List<RemoteTrack> =
        relatedTracks.flatMap { source -> guarded { source.relatedTo(seed, RELATED_TRACKS) } }

    internal sealed interface Query {
        val text: String

        data class Genre(override val text: String) : Query

        data class Artist(val name: String) : Query {
            override val text: String get() = name

            fun matches(track: RemoteTrack): Boolean = SongIdentity.artist(name) in SongIdentity.artists(track.artist)
        }
    }

    private suspend fun relatedTo(artist: String): List<String> = relatedCache[artist] ?: guarded {
        similarArtists.similarTo(artist, RELATED_PER_ARTIST)
    }.also { if (it.isNotEmpty()) relatedCache[artist] = it }

    private suspend fun <T> guarded(block: suspend () -> List<T>): List<T> = try {
        withTimeoutOrNull(QUERY_TIMEOUT_MS) { block() }.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Una fuente caída no impide mostrar lo de las demás.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.RECO_SIMILAR_ARTISTS, e)
        emptyList()
    }

    internal companion object {
        const val QUERIES_PER_PAGE = 2
        const val POPULAR_QUERIES_PER_PAGE = 3

        /** Cuántas de cada artista cuentan como "sus éxitos" (los primeros resultados de la plataforma). */
        const val TOP_HITS = 5
        const val GENRE_HITS = 12
        const val POPULAR_PER_QUERY = 20

        /** "Música popular": lo que pasa del millón; si casi nada llega, lo que pasa de cien mil. */
        const val MILLION = 1_000_000L
        const val MIN_POPULAR_VIEWS = 100_000L
        const val MIN_HITS_PER_PAGE = 6

        private val HIT_VARIANTS = listOf("", "top", "greatest hits")
        const val SEEDS_PER_PAGE = 3
        const val RELATED_TRACKS = 20
        const val SEED_ARTISTS = 4
        const val RELATED_PER_ARTIST = 8
        const val QUERY_TIMEOUT_MS = 12_000L
        private const val MAJORITY_NUM = 2
        private const val MAJORITY_DEN = 5

        /** Qué tan cerca está una sugerencia de "Por descubrir"; por debajo de [MIN_CLOSENESS] no entra. */
        private const val PER_SEED = 2
        private const val AMONG_FIRST = 1
        private const val NEAR_ARTIST = 2
        private const val DEEP_CUT = 2
        const val MIN_CLOSENESS = 3

        /** Las primeras de "a continuación" son las que más se parecen; después YouTube se va a otros estilos. */
        const val FIRST_RELATED = 6
        const val MAX_PER_ARTIST = 3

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

        /** El estilo de nicho de la cola ("anime", "k-pop"…) si es el 40 % de las etiquetas o más; si no, null. */
        fun nicheStyle(seeds: List<Track>): String? {
            val tagged = seeds.mapNotNull { it.genre?.takeIf(String::isNotBlank) }
            val styles = tagged.mapNotNull { NICHE.find(it)?.value?.lowercase() }
            if (styles.isEmpty() || styles.size * MAJORITY_DEN < tagged.size * MAJORITY_NUM) return null
            return styles.groupingBy { it }.eachCount().maxBy { it.value }.key
        }

        /** De más a menos vistas, solo lo que pasa del millón (o, si casi nada llega, de [MIN_POPULAR_VIEWS]). */
        fun mostViewed(found: List<RemoteTrack>): List<RemoteTrack> {
            val hits = found.filter { (it.views ?: 0) >= MILLION }
            // Sin vistas (otra fuente) o un estilo pequeño: lo que más se acerque, para que la página no quede vacía.
            val chosen = if (hits.size >= MIN_HITS_PER_PAGE) {
                hits
            } else {
                found.filter { (it.views ?: MIN_POPULAR_VIEWS) >= MIN_POPULAR_VIEWS }.ifEmpty { found }
            }
            return chosen.sortedByDescending { it.views ?: 0 }
        }

        /**
         * "Por descubrir" solo con lo cercano. Puntos: por cada canción de la cola que la sugiere ([PER_SEED]), si está
         * entre las primeras [FIRST_RELATED] de "a continuación" ([AMONG_FIRST]), si es de un artista de la cola o
         * parecido ([NEAR_ARTIST]) y si es una canción menos conocida de un artista parecido ([DEEP_CUT]). Entra lo que
         * llega a [MIN_CLOSENESS], de la más a la menos cercana y como mucho [MAX_PER_ARTIST] por artista.
         */
        fun closest(
            related: List<List<RemoteTrack>>,
            deepCuts: List<RemoteTrack>,
            nearArtists: Set<String>,
            random: Random,
        ): List<RemoteTrack> {
            val tracks = LinkedHashMap<String, RemoteTrack>()
            val score = HashMap<String, Int>()
            fun add(track: RemoteTrack, points: Int) {
                val key = SongIdentity.key(track.title, track.artist)
                tracks.putIfAbsent(key, track)
                score[key] = (score[key] ?: 0) + points
            }
            related.forEach { list ->
                list.distinctBy { SongIdentity.key(it.title, it.artist) }
                    .forEachIndexed { position, track -> add(track, PER_SEED + if (position < FIRST_RELATED) AMONG_FIRST else 0) }
            }
            deepCuts.forEach { add(it, DEEP_CUT) }
            tracks.forEach { (key, track) ->
                if (SongIdentity.artists(track.artist).any { it in nearArtists }) score[key] = score.getValue(key) + NEAR_ARTIST
            }
            // Entre las igual de cercanas, un orden al azar (fijo por página) para que no salga siempre lo mismo.
            val tieBreak = tracks.keys.shuffled(random).withIndex().associate { (index, key) -> key to index }
            val perArtist = HashMap<String, Int>()
            return tracks.keys
                .filter { score.getValue(it) >= MIN_CLOSENESS }
                .sortedWith(compareByDescending<String> { score.getValue(it) }.thenBy { tieBreak.getValue(it) })
                .map { tracks.getValue(it) }
                .filter { track ->
                    val artist = SongIdentity.artist(track.artist)
                    (perArtist.merge(artist, 1, Int::plus) ?: 0) <= MAX_PER_ARTIST
                }
        }

        fun <T> interleave(a: List<T>, b: List<T>): List<T> = buildList {
            for (i in 0 until maxOf(a.size, b.size)) {
                a.getOrNull(i)?.let(::add)
                b.getOrNull(i)?.let(::add)
            }
        }
    }
}
