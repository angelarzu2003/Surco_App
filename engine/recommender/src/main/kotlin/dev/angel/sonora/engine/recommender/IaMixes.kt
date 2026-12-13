package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RankWeights
import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.engine.recommender.TasteModel.Companion.key
import dev.angel.sonora.engine.recommender.ia.IaKeys
import dev.angel.sonora.engine.recommender.ia.IaPlay
import dev.angel.sonora.engine.recommender.ia.IaScorer
import dev.angel.sonora.engine.recommender.ia.IaSong
import dev.angel.sonora.engine.recommender.ia.asSeed
import dev.angel.sonora.engine.recommender.ia.toRemote

/**
 * Las mezclas nuevas con la IA (mejoras 5.2–5.4, ADR 0040): la radio de un artista, "Sugerir canciones" y las estaciones
 * por idioma. [DefaultRecommender] pone lo de internet, el filtro de "solo música" y anota lo servido; aquí se arman.
 */
internal class IaMixes(
    private val ia: IaScorer,
    private val ranking: IaRanking,
    private val catalog: OnlineCatalog,
    private val config: RecommenderConfig,
    /** Una consulta con tiempo límite: si falla o tarda, vacía. */
    private val guarded: suspend (suspend () -> List<Track>) -> List<Track>,
) {
    /** Las suyas, "de <artista>"; las demás, "se escucha junto con <artista>". */
    fun artistReason(track: Track, artist: String): RecommendationReason =
        if (IaKeys.mainArtist(track.artist) == IaKeys.mainArtist(artist)) {
            RecommendationReason.Artist(artist)
        } else {
            RecommendationReason.RelatedArtist(track.artist, artist)
        }

    /** Sus canciones del mapa y las vecinas del promedio de sus direcciones (radio de un artista). */
    suspend fun artistNearby(model: TasteModel, artist: String, top: List<IaSong>): List<RemoteCandidate> {
        val songs = if (top.isEmpty()) emptyList() else ia.near(emptyList(), ARTIST_NEIGHBORS, rows = top.map { it.row }).orEmpty()
        return fromMap(model, top + songs, emptySet()) { artistReason(it, artist) }
    }

    /**
     * La radio de [artist] con sus [candidates]: las [top] van al final del historial de la torre (escalón 10), se ordena
     * con el puntaje de siempre y como mucho 1 de cada 3 es suya.
     */
    suspend fun artistMix(
        model: TasteModel,
        weights: RankWeights,
        artist: String,
        top: List<IaSong>,
        candidates: List<RemoteCandidate>,
    ): Mix {
        val seeds = top.mapIndexed { i, song -> IaPlay(song.asSeed(), model.nowMs + i * IaStations.STEP_10_MS, 0, song.row) }
        val scores = ranking.scores(model, IaRanking.tracksOf(candidates), extraPlays = seeds)
        val builder = MixBuilder(model, weights, config, externalOnly = true, ia = scores)
        val ranked = candidates.map(builder::scoreRemote).distinctBy { it.track.id }.sortedByDescending { it.score }
        val items = IaStations.artistShare(ranked.distinctBy { IaKeys.version(it.track.artist, it.track.title) }, artist)
            .take(config.mixSize)
        return Mix(artistMixId(artist), MixKind.ARTIST_RADIO, artist, Ordering.limitArtistRuns(items, config.maxSameArtistInARow))
    }

    /**
     * "Sugerir canciones" (mejora 5.3): la playlist hace de historial (en su orden, escalón 10) y las candidatas son las
     * vecinas en el mapa de sus canciones; sin lo que ya tiene ni otras versiones, ni lo hecho con IA ni lo rechazado.
     * null si la IA no está o menos de 3 canciones de la playlist están en el mapa.
     */
    suspend fun suggestions(model: TasteModel, name: String, tracks: List<Track>): Mix? {
        val named = tracks.takeLast(IaStations.PLAYLIST_LOOKUP).map(ranking::named)
        val songs = ia.near(named, SUGGESTION_POOL, minSeeds = IaStations.MIN_PLAYLIST_IN_MAP) ?: return null
        val inPlaylist = tracks.mapTo(HashSet()) { it.id }
        val candidates = fromMap(model, IaStations.notInPlaylist(songs, named + tracks), tracks.toSet()) {
            RecommendationReason.AiDiscovery
        }
            .filterNot { it.track.id in inPlaylist }
        val scores = ranking.scoresFor(
            IaStations.playlistHistory(named, model.nowMs),
            candidates.map { it.track },
            model.nowMs,
            explainFrom = named.filter { it.id !in model.disliked },
        )
        val items = candidates.map { candidate ->
            val like = scores?.similarTo?.get(candidate.track.id)
            val reason = like?.let { RecommendationReason.SimilarTo(it.title, it.artist) } ?: RecommendationReason.AiDiscovery
            Recommendation(candidate.track, reason, scores?.of(candidate.track.id) ?: candidate.evidence)
        }.sortedByDescending { it.score }
        // Las vecinas de una lista se juntan en pocos artistas (en el Vivo, 9 de 20 eran de Eve): como mucho 2 de cada uno.
        val perArtist = HashMap<String, Int>()
        val varied = items.filter { item ->
            val main = IaKeys.mainArtist(item.track.artist)
            val count = perArtist.getOrDefault(main, 0)
            (count < SUGGESTIONS_PER_ARTIST).also { if (it) perArtist[main] = count + 1 }
        }.take(SUGGESTIONS)
        return Mix("suggestions-${name.key()}", MixKind.SUGGESTIONS, name, varied)
    }

    /** La estación de un idioma: lo que la IA calcula para ti, solo de ese idioma, sin instrumentales ni lo ya escuchado. */
    suspend fun language(model: TasteModel, code: String): Mix {
        val songs = ia.station(code, ranking.history(model), model.nowMs, LANGUAGE_MIX)
        val candidates = fromMap(model, songs, emptySet()) { RecommendationReason.AiDiscovery }
            .filter { model.lastPlayed[it.track.id] == null }
        val scores = ranking.scores(model, candidates.map { it.track })
        // El orden ya es el de la IA (con la rareza); lo que saltaste en esta sesión baja (mejora C).
        val items = candidates.map { candidate ->
            val like = scores?.similarTo?.get(candidate.track.id)
            val reason = like?.let { RecommendationReason.SimilarTo(it.title, it.artist) } ?: RecommendationReason.AiDiscovery
            Recommendation(candidate.track, reason, candidate.evidence + model.sessionReaction.adjust(candidate.track.artist))
        }.sortedByDescending { it.score }
        return Mix(languageMixId(code), MixKind.LANGUAGE, code, Ordering.limitArtistRuns(items, config.maxSameArtistInARow))
    }

    /**
     * Canciones del mapa de la IA como candidatas: solo las que tienen su video de YouTube (suenan sin buscarlas), sin
     * versiones repetidas ni de [exclude], sin lo que ya tienes en el teléfono, rechazaste o no es una canción. La
     * evidencia baja con su lugar en la lista (la más cercana primero), por debajo de lo que sugiere la plataforma.
     */
    suspend fun fromMap(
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

    companion object {
        /** Vecinas del mapa que se suman a la radio de una canción, y a la de un artista (mejora 5.2). */
        const val RADIO_NEIGHBORS = 100
        const val ARTIST_NEIGHBORS = 100

        /** Las más escuchadas de un artista que hacen de semilla de su radio. */
        const val ARTIST_SEEDS = 5

        /** Una vecina del mapa pesa como mucho esto (lo primero de la radio de YouTube Music llega a 1). */
        const val MAP_EVIDENCE = 0.6f

        /** "Sugerir canciones": vecinas que se buscan y sugerencias que se muestran (mejora 5.3). */
        const val SUGGESTION_POOL = 150
        const val SUGGESTIONS = 20
        const val SUGGESTIONS_PER_ARTIST = 2

        /** Canciones de una estación por idioma (mejora 5.4). */
        const val LANGUAGE_MIX = 30

        fun artistMixId(artist: String) = "artist-radio-${artist.key()}"

        fun languageMixId(code: String) = "language-$code"
    }
}
