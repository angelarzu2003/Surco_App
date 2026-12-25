package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.SongIdentities
import dev.angel.sonora.engine.recommender.ia.IaKeys
import dev.angel.sonora.engine.recommender.ia.IaPlay
import dev.angel.sonora.engine.recommender.ia.IaScorer
import dev.angel.sonora.engine.recommender.ia.IaScores
import dev.angel.sonora.engine.recommender.ia.IaSong
import java.util.concurrent.ConcurrentHashMap

/**
 * Lo que la IA le aporta al recomendador (ADR 0035): los puntajes de cada tanda de candidatas y el filtro duro de
 * música hecha con IA. Sin modelo, [scores] da null y [filter] no quita nada: todo queda igual que antes.
 */
internal class IaRanking(private val scorer: IaScorer, private val identities: SongIdentities = SongIdentities.NONE) {

    /** Las que la base marcó como hechas con IA; se acumulan para filtrar también lo guardado de antes. */
    private val aiMade: MutableSet<TrackId> = ConcurrentHashMap.newKeySet()

    /** La última tanda se ordenó con la IA: entonces también se quitan las versiones repetidas. */
    @Volatile private var active = false

    /**
     * Puntajes de [candidates] según el historial de [model] (y [extra] al final, como la semilla de un radio; o
     * [extraPlays], como las canciones de un artista para su radio). También aprende cuáles son música hecha con IA,
     * aunque no se use la IA para ordenar.
     */
    suspend fun scores(
        model: TasteModel,
        candidates: Collection<Track>,
        extra: Track? = null,
        extraPlays: List<IaPlay> = emptyList(),
    ): IaScores? {
        if (candidates.isEmpty()) return null
        val history = history(model) + listOfNotNull(extra?.let { IaPlay(it, model.nowMs, it.durationMs) })
        aiMade += scorer.aiMade(candidates + history.map { it.track })
        // "Por qué te la recomiendo" (mejora 5.1): nunca con una rechazada, saltada a menudo o hecha con IA.
        val explainFrom = history.map { it.track }.filter { it.id !in model.disliked && it.id !in aiMade }.distinctBy { it.id }
        return scorer.score(history + extraPlays, candidates, model.nowMs, explainFrom).also { active = it != null }
    }

    /**
     * Puntajes con un historial que no es el de escuchas (las canciones de una playlist para "Sugerir canciones",
     * mejora 5.3); el motivo se busca entre [explainFrom].
     */
    suspend fun scoresFor(history: List<IaPlay>, candidates: Collection<Track>, nowMs: Long, explainFrom: List<Track>): IaScores? {
        if (candidates.isEmpty()) return null
        aiMade += scorer.aiMade(candidates)
        return scorer.score(history, candidates, nowMs, explainFrom.filter { it.id !in aiMade })
    }

    /** Las que la IA sabe que son música hecha con IA (de las tandas ya vistas). */
    fun isAiMade(id: TrackId): Boolean = id in aiMade

    /** "Descubre con IA": hasta [limit] canciones del mapa cerca de tus gustos, de artistas que no escuchas. */
    suspend fun discoveries(model: TasteModel, limit: Int): List<IaSong> = scorer.discover(history(model), model.nowMs, limit)

    /**
     * El historial para la IA. Las canciones del teléfono van con su nombre real si ya se identificó (y su video de
     * YouTube: así se encuentran exactas en el mapa), no con el nombre del archivo.
     */
    fun history(model: TasteModel): List<IaPlay> = model.history.mapNotNull { event ->
        model.tracks[event.trackId]?.let { IaPlay(named(it), event.startedAtMs, event.durationMs) }
    }

    fun named(track: Track): Track {
        if (track.isRemote) return track
        val identity = identities.known(track) ?: return track
        val uri = identity.youtubeId?.let { RemoteTrack.remoteUri(TrackSource.YOUTUBE, it) } ?: track.uri
        return track.copy(artist = identity.artist, title = identity.title, uri = uri)
    }

    /** Busca el nombre real de las canciones del teléfono de tu historial que falten (en segundo plano, con red). */
    suspend fun identifyHistory(model: TasteModel, limit: Int) =
        identities.identifyAll(model.history.mapNotNull { model.tracks[it.trackId] }.asReversed(), limit)

    /**
     * Sin las hechas con IA y, si la IA ordenó, sin dos versiones de la misma canción (artista principal + título). Una
     * misma canción nunca queda dos veces: las listas de Inicio la usan de llave y con una repetida la app se cerraría.
     */
    fun filter(mix: Mix): Mix {
        val clean = mix.items.distinctBy { it.track.id }.filterNot { it.track.id in aiMade }
        val unique = if (active) clean.distinctBy { IaKeys.version(it.track.artist, it.track.title) } else clean
        return if (unique.size == mix.items.size) mix else mix.copy(items = unique)
    }

    companion object {
        /** Todas las canciones de las candidatas en línea de una tanda. */
        fun tracksOf(vararg lists: List<RemoteCandidate>): List<Track> =
            lists.flatMap { list -> list.map { it.track } }.distinctBy { it.id }
    }
}
